// Library.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.extractor.metadata.Chapter as InnerChapter
import androidx.media3.inspector.MetadataRetriever
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** A folder of the phone with sound in it. */
class Folder(val dir: String, val count: Int, val ms: Long)

/** The books on the phone: finds them through the phone's own list of audio files, reads the chapters inside, adds new ones. */
object Library {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var books by mutableStateOf<List<Book>>(emptyList()); private set
    var folders by mutableStateOf<List<Folder>>(emptyList()); private set
    val busy get() = searches > 0
    private var searches by mutableIntStateOf(0)
    /** What is being copied now, for the screen. */
    var adding by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null)
    private val one = Mutex()

    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    fun allowed(c: Context = App.ctx) = c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun reload() { books = Store.books() }

    /** [deep]: first ask the phone to look through the folders, for files that came over the cable a moment ago. */
    fun scan(deep: Boolean = false) = scope.launch {
        reload()
        if (!allowed()) return@launch
        searches++
        try {
            one.withLock {
                withContext(Dispatchers.IO) {
                    if (deep) refreshPhoneList()
                    val all = query()
                    val roots = Prefs.roots
                    val groups = books(all, roots)
                    Store.sync(groups)
                    withContext(Dispatchers.Main) {
                        reload()
                        Play.renew()
                        folders = all.groupBy { it.dir }.map { (d, l) -> Folder(d, l.size, l.sumOf { it.ms }) }.sortedWith { a, b -> natural.compare(a.dir, b.dir) }
                    }
                    val fresh = Store.unprobed(groups.flatMap { it.files }.filter { it.ms <= 0 || it.ext in setOf("m4b", "m4a", "mka", "mp3") })
                    fresh.forEach { probe(it) }
                    if (fresh.isNotEmpty()) { Store.sync(groups); withContext(Dispatchers.Main) { reload(); Play.renew() } }
                }
            }
        } catch (e: Exception) { Diag.e("Поиск книг не удался", e); message = "Не получилось прочитать список файлов" } finally { searches-- }
    }

    private fun refreshPhoneList() {
        val base = Environment.getExternalStorageDirectory().path
        val done = java.util.concurrent.CountDownLatch(Prefs.roots.size)
        MediaScannerConnection.scanFile(App.ctx, Prefs.roots.map { "$base/$it" }.toTypedArray(), null) { _, _ -> done.countDown() }
        done.await(60, TimeUnit.SECONDS)
    }

    private fun query(): List<Found> {
        val m = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val cols = arrayOf("_id", "relative_path", "_display_name", "duration", "_size", "title", "album", "artist")
        val skip = listOf("Ringtones/", "Notifications/", "Alarms/", "Android/")
        return App.ctx.contentResolver.query(m, cols, "is_pending = 0", null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val dir = c.getString(1) ?: continue
                    if (skip.none { dir.startsWith(it) })
                        add(Found(ContentUris.withAppendedId(m, c.getLong(0)).toString(), dir, c.getString(2) ?: continue, c.getLong(3), c.getLong(4), c.getString(5), c.getString(6), c.getString(7)))
                }
            }
        } ?: error("телефон не дал список файлов")
    }

    private fun probe(f: Found) {
        val counted = if (f.ext != "mp3") null else runCatching { App.ctx.contentResolver.openInputStream(Uri.parse(f.uri))?.use(Mp3::count) }.onFailure { Diag.w("Длина mp3 не посчитана", it) }.getOrNull()
        // A short mp3 is one chapter for sure, there is nothing more to look for.
        if (f.ext == "mp3" && f.ms in 1..30 * 60_000) { Store.probed(f, counted ?: f.ms, emptyList()); return }
        try {
            MetadataRetriever.Builder(App.ctx, MediaItem.fromUri(f.uri)).build().use { r ->
                val groups = r.retrieveTrackGroups().get(60, TimeUnit.SECONDS)
                val inner = (0 until groups.length).flatMap { i ->
                    groups[i].getFormat(0).metadata?.let { m -> (0 until m.length()).map { m[it] } }.orEmpty().filterIsInstance<InnerChapter>()
                }.filter { !it.isHidden && it.startTimeMs != C.TIME_UNSET }.map { it.startTimeMs to (tag(it.title?.value) ?: "") }.distinctBy { it.first }.sortedBy { it.first }
                val us = r.retrieveDurationUs().get(60, TimeUnit.SECONDS)
                Store.probed(f, counted ?: if (us == C.TIME_UNSET) f.ms else us / 1000, inner)
            }
        } catch (e: Exception) {
            Diag.w("Главы внутри файла не прочитаны", e)
            Store.probed(f, counted ?: f.ms, emptyList())
        }
    }

    // Adding

    fun nameOf(u: Uri): String = runCatching {
        App.ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: u.lastPathSegment?.substringAfterLast('/') ?: "книга"

    /** Copies the files, or what is inside the archives, into Audiobooks/[title]. */
    fun add(uris: List<Uri>, title: String) = scope.launch {
        if (adding != null) { message = "Дождитесь, пока скопируется предыдущая книга"; return@launch }
        val folder = folderName(title).ifEmpty { "Новая книга" }
        adding = folder
        try {
            val n = withContext(Dispatchers.IO) {
                val made = mutableListOf<Uri>()
                val dir = "Audiobooks/${free(folder)}/"
                try {
                    uris.forEach { copy(it, dir, made) }
                    // The book appears whole or not at all.
                    made.forEach { App.ctx.contentResolver.update(it, ContentValues().apply { put("is_pending", 0) }, null, null) }
                } catch (e: Exception) { made.forEach { runCatching { App.ctx.contentResolver.delete(it, null, null) } }; throw e }
                made.size
            }
            message = if (n == 0) "Внутри нет звуковых файлов" else "Книга добавлена: $folder"
            if (n > 0 && "Audiobooks/" !in Prefs.roots) Prefs.roots += "Audiobooks/"
        } catch (e: Exception) {
            Diag.e("Книга не скопирована", e)
            message = if ("ENOSPC" in e.toString()) "Не хватает места в телефоне" else "Не получилось скопировать: файл не читается"
        } finally { adding = null; scan() }
    }

    /** The same book added again goes to a folder of its own and does not mix with the first one. */
    private fun free(folder: String): String {
        fun taken(d: String) = App.ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf("_id"), "relative_path LIKE ?", arrayOf("Audiobooks/$d/%"), null)?.use { it.count > 0 } == true
        return if (!taken(folder)) folder else generateSequence(2) { it + 1 }.map { "$folder ($it)" }.first { !taken(it) }
    }

    private fun copy(u: Uri, dir: String, made: MutableList<Uri>) {
        val name = nameOf(u)
        val open = { App.ctx.contentResolver.openInputStream(u) ?: error("файл не открылся") }
        val zip = name.endsWith(".zip", true) || App.ctx.contentResolver.getType(u)?.contains("zip") == true
        if (!zip) {
            val known = name.substringAfterLast('.', "").lowercase() in AUDIO
            val ext = if (known) "" else AUDIO.entries.firstOrNull { it.value == App.ctx.contentResolver.getType(u) }?.let { ".${it.key}" } ?: return
            open().use { write(it, dir, name + ext, made) }
            return
        }
        fun each(act: (String, InputStream) -> Unit) = ZipInputStream(open().buffered(1 shl 16), Charset.forName("IBM866")).use { z ->
            while (true) { val e = z.nextEntry ?: break; if (!e.isDirectory) act(e.name, z) }
        }
        val names = mutableListOf<String>(); each { n, _ -> names += n }
        val plan = zipPlan(names)
        each { n, z -> plan[n]?.let { (sub, file) -> write(z, dir + sub, file, made) } }
    }

    private fun write(from: InputStream, dir: String, name: String, made: MutableList<Uri>) {
        val r = App.ctx.contentResolver
        val v = ContentValues().apply {
            put("_display_name", name); put("relative_path", dir); put("is_pending", 1)
            put("mime_type", AUDIO[name.substringAfterLast('.').lowercase()])
        }
        val u = r.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: error("телефон не дал создать файл")
        made += u
        r.openOutputStream(u)!!.use { from.copyTo(it, 1 shl 18) }
    }
}
