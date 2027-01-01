// Update.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

/** A published version: the file and what it must be. */
data class Release(val version: String, val url: String, val size: Long, val sha256: String)

/** "1.10" is newer than "1.9"; anything that is not numbers with dots is never newer. */
fun newer(a: String, b: String): Boolean {
    fun parts(s: String) = s.split('.').map { it.toIntOrNull() }.takeIf { null !in it }?.filterNotNull()
    val x = parts(a) ?: return false; val y = parts(b) ?: return false
    for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 }); if (d != 0) return d > 0 }
    return false
}

/** The answer of GitHub about the latest release; null: there is no file of the app with a checksum in it. */
fun release(json: String): Release? {
    val o = JSONObject(json); val files = o.optJSONArray("assets") ?: return null
    for (i in 0 until files.length()) {
        val f = files.getJSONObject(i); val sum = f.optString("digest")
        if (f.optString("name").endsWith(".apk") && sum.startsWith("sha256:")) return Release(o.getString("tag_name").removePrefix("v"), f.getString("browser_download_url"), f.getLong("size"), sum.removePrefix("sha256:").lowercase())
    }
    return null
}

/**
 * New versions from the releases on GitHub. This is the only reason for the app to go online, and it sends nothing about the person or the books.
 * Android itself accepts an update only with the signature of the version that is already installed.
 */
object Update {
    enum class Now { REST, LOOKING, LOADING, INSTALLING }
    var now by mutableStateOf(Now.REST); private set
    var share by mutableFloatStateOf(0f); private set
    /** What to tell about the last try. */
    var said by mutableStateOf<String?>(null)
    private val busy = AtomicBoolean()
    private val io = Executors.newSingleThreadExecutor()
    private const val DAY = 24 * 3600_000L
    private const val JOB = 1
    private const val DAMAGED = "файл скачался с ошибкой, попробуйте ещё раз"

    /** The newer version that is known of, or null. */
    val found get() = Prefs.newVersion.takeIf { newer(it, BuildConfig.VERSION_NAME) }
    fun mayInstall(c: Context) = c.packageManager.canRequestPackageInstalls()

    /** The page of the phone with the one permission that is needed. */
    fun askRight(c: Context) {
        runCatching { c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))) }
            .onFailure { Diag.w("Страница разрешения на установку не открылась", it); said = "Телефон не открыл страницу разрешения" }
    }

    /** Once a day, over Wi-Fi, when the phone lies unused. */
    fun plan(c: Context) {
        val s = c.getSystemService(JobScheduler::class.java)
        if (!Prefs.autoUpdate) { s.cancel(JOB); return }
        if (s.getPendingJob(JOB) != null) return
        s.schedule(JobInfo.Builder(JOB, ComponentName(c, UpdateJob::class.java)).setPeriodic(DAY).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresDeviceIdle(true).build())
    }

    /** The app has been opened: look, but not more often than once a day, and change nothing. */
    fun glance() { if (Prefs.autoUpdate && System.currentTimeMillis() - Prefs.looked !in 0 until DAY) run(quiet = true) { look() } }
    fun check() = run { if (look() == null) said = "У вас последняя версия" }
    fun install() = run { look()?.let { put(it) } ?: run { said = "У вас последняя версия" } }
    /** By itself at night. Installing closes the app, so nobody must be listening or looking. */
    fun night(done: () -> Unit) = run(quiet = true, done) {
        val r = look()
        if (r != null && mayInstall(App.ctx) && free()) put(r, ::free)
    }
    private fun free() = !Play.playing && !App.ctx.getSystemService(PowerManager::class.java).isInteractive && System.currentTimeMillis() - (Store.book(Prefs.last)?.played ?: 0) > 30 * 60_000

    private fun run(quiet: Boolean = false, done: () -> Unit = {}, work: () -> Unit) {
        if (!busy.compareAndSet(false, true)) return done()
        said = null
        io.execute {
            try { work() } catch (e: Exception) {
                Diag.w("Обновление не получилось", e)
                if (!quiet) said = if (e is IOException) "Не получилось связаться с GitHub. Проверьте интернет и попробуйте ещё раз" else "Обновление не получилось: ${e.message}"
            }
            if (now != Now.INSTALLING) now = Now.REST
            busy.set(false); done()
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 30_000; setRequestProperty("User-Agent", "Chitalka-SD")
        if (responseCode != 200) { val code = responseCode; disconnect(); throw IOException("ответ $code") }
    }

    /** The published version if it is newer than this one. */
    private fun look(): Release? {
        now = Now.LOOKING
        val h = open(BuildConfig.UPDATES)
        val r = try { release(h.inputStream.bufferedReader().readText()) } finally { h.disconnect() }
        Prefs.looked = System.currentTimeMillis()
        val new = r?.takeIf { newer(it.version, BuildConfig.VERSION_NAME) }
        Prefs.newVersion = new?.version.orEmpty()
        Diag.i("Проверка обновлений: на GitHub ${r?.version ?: "нет файла"}")
        return new
    }

    private fun put(r: Release, still: () -> Boolean = { true }) {
        now = Now.LOADING; share = 0f
        val c = App.ctx; val file = File(c.cacheDir, "update.apk")
        try {
            val sum = MessageDigest.getInstance("SHA-256"); var got = 0L
            val h = open(r.url)
            try {
                h.inputStream.use { from -> file.outputStream().use { to ->
                    val b = ByteArray(64 * 1024)
                    while (true) {
                        val n = from.read(b); if (n < 0) break
                        got += n; if (got > r.size) error(DAMAGED)
                        to.write(b, 0, n); sum.update(b, 0, n); share = got.toFloat() / r.size
                    }
                } }
            } finally { h.disconnect() }
            if (sum.digest().joinToString("") { "%02x".format(it) } != r.sha256) error(DAMAGED)
            if (!still()) { Diag.i("Обновление отложено: телефоном пользуются"); return }
            val installer = c.packageManager.packageInstaller
            installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } } // what an earlier try left
            val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(c.packageName); setSize(r.size); setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            })
            installer.openSession(id).use { s ->
                s.openWrite("app", 0, r.size).use { o -> file.inputStream().use { it.copyTo(o) }; s.fsync(o) }
                now = Now.INSTALLING
                Diag.i("Ставлю ${r.version}")
                s.commit(PendingIntent.getBroadcast(c, id, Intent(c, UpdateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
            }
        } catch (e: Exception) { now = Now.REST; throw e } finally { file.delete() }
    }

    /** The phone's answer about the installation; after a success this version is already gone. */
    fun answer(c: Context, i: Intent) {
        val s = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        now = Now.REST
        if (s == PackageInstaller.STATUS_SUCCESS) return
        if (s == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Diag.i("Телефон спрашивает об установке")
            // At night nobody sees the question: the card on the shelf stays and asks later.
            if (c.getSystemService(PowerManager::class.java).isInteractive) IntentCompat.getParcelableExtra(i, Intent.EXTRA_INTENT, Intent::class.java)?.let { q -> runCatching { c.startActivity(q.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            return
        }
        Diag.w("Телефон не поставил обновление: $s ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        said = if (s == PackageInstaller.STATUS_FAILURE_ABORTED) "Установка отменена" else if (s == PackageInstaller.STATUS_FAILURE_STORAGE) "Не хватает места в памяти телефона" else if (s == PackageInstaller.STATUS_FAILURE_BLOCKED) "Телефон запретил установку" else "Телефон не поставил обновление"
    }
}

class UpdateJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean { Update.night { jobFinished(p, false) }; return true }
    override fun onStopJob(p: JobParameters) = false
}

/** What the phone says about the installation, and the first start after it. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) { Diag.i("Обновлено до ${BuildConfig.VERSION_NAME}"); PlayerWidget.refresh() } else Update.answer(c, i)
    }
}

/** The button that does everything: asks for the permission if there is none yet, then loads and installs. */
@Composable
private fun UpdateButton(modifier: Modifier = Modifier) {
    val c = LocalContext.current
    var waiting by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { if (waiting) { waiting = false; if (Update.mayInstall(c)) Update.install() else Update.said = "Без разрешения телефон не даст поставить обновление" }; onPauseOrDispose {} }
    when (Update.now) {
        Update.Now.LOADING -> Column(modifier.fillMaxWidth()) { Text("Скачиваю", style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.height(8.dp)); LinearProgressIndicator({ Update.share }, Modifier.fillMaxWidth()) }
        Update.Now.INSTALLING -> Text("Ставлю. Приложение закроется, через несколько секунд откройте его снова.", modifier)
        else -> Button({ if (Update.mayInstall(c)) Update.install() else { waiting = true; Update.askRight(c) } }, modifier, enabled = Update.now == Update.Now.REST) { Text("Обновить") }
    }
}

@Composable
private fun hint() = if (Update.mayInstall(LocalContext.current)) "Книги, места и закладки останутся. Приложение на несколько секунд закроется." else "Телефон один раз попросит разрешить установку: включите переключатель и вернитесь назад. Книги, места и закладки останутся."

/** On the shelf: only when there is something to install. */
@Composable
fun UpdateCard() {
    val v = Update.found ?: return
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(18.dp, 14.dp), Arrangement.spacedBy(10.dp)) {
            Label("Вышла версия $v", hint()); UpdateButton()
            Update.said?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
fun UpdatesScreen(back: () -> Unit) = Page("Обновления", back) {
    val c = LocalContext.current
    var may by remember { mutableStateOf(Update.mayInstall(c)) }
    LifecycleResumeEffect(Unit) { may = Update.mayInstall(c); onPauseOrDispose {} }
    val v = Update.found
    Block("Версия ${BuildConfig.VERSION_NAME}") {
        Cell {
            Column(Modifier.fillMaxWidth().padding(18.dp, 14.dp), Arrangement.spacedBy(10.dp)) {
                if (v != null) { Label("Вышла версия $v", hint()); UpdateButton() }
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton({ Update.check() }, enabled = Update.now == Update.Now.REST) { Text(if (Update.now == Update.Now.LOOKING) "Проверяю…" else "Проверить сейчас") }
                }
                Update.said?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
    Block("Автоматически", "Новые версии берутся со страницы приложения на GitHub. Больше ни за чем приложение в интернет не ходит: о вас и о книгах ничего не отправляется.") {
        Toggle("Обновлять автоматически", "Раз в сутки, по Wi-Fi, пока телефон лежит без дела и книга не играет", Prefs.autoUpdate) { Prefs.autoUpdate = it; Update.plan(c) }
        if (Prefs.autoUpdate && !may) Item("Разрешить установку", "Без этого приложение только сообщит о новой версии. Включите переключатель и вернитесь назад", R.drawable.ic_lock, 0xFFB8382C) { Update.askRight(c) }
    }
}
