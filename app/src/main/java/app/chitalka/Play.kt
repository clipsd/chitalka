// Play.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.content.ComponentName
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

/** The book that is open now, as the screens see it. Changed only on the main thread, by [PlayService]. */
object Play {
    var book by mutableStateOf<Book?>(null)
    var tracks by mutableStateOf<List<Track>>(emptyList()); private set
    var chapters by mutableStateOf<List<Chapter>>(emptyList()); private set
    var playing by mutableStateOf(false)
    /** The place in the whole book, ms. */
    var pos by mutableLongStateOf(0L)
    var speed by mutableFloatStateOf(1f)
    /** Left until the book stops, ms; 0: no timer. */
    var timer by mutableLongStateOf(0L)
    var timerChapter by mutableStateOf(false)
    /** The chapter at the end of which the book stops; -1: the timer goes by minutes. */
    var stopChapter by mutableIntStateOf(-1)
    /** Where the listener was before a far jump. */
    var before by mutableStateOf<Long?>(null)
    var beforeAt by mutableLongStateOf(0L)
    /** The timer has stopped the book, perhaps the listener slept: where the timer was started. */
    var slept by mutableStateOf<Long?>(null)
    /** The latest signals of the headphones: when and which key. */
    var testing = false
    val keys = androidx.compose.runtime.mutableStateListOf<Pair<Long, Int>>()
    var error by mutableStateOf<String?>(null)
    val total get() = tracks.lastOrNull()?.let { it.start + it.ms } ?: 0

    fun load(b: Book) {
        book = b; tracks = Store.tracks(b.id); chapters = Store.chapters(tracks)
        pos = if (b.done) 0 else b.pos.coerceIn(0, total); before = null; error = null
        findSlept()
        speed = if (b.speed > 0) b.speed else Prefs.speed
    }
    fun findSlept() {
        val l = Store.past(book?.id ?: return, tracks)
        slept = if (l.firstOrNull()?.why == Why.SLEEP) l.firstOrNull { it.why == Why.TIMER }?.pos else null
    }
    /** The phone has been searched: lengths, addresses or chapters of the open book may be new. */
    fun renew() {
        val b = book ?: return
        if (tracks.isEmpty()) return
        val now = Store.tracks(b.id)
        fun List<Track>.same() = map { Triple(it.path, it.uri, it.ms) }
        if (now.isEmpty() || now.same() == tracks.same()) { chapters = Store.chapters(tracks); return }
        val s = PlayService.live
        if (s != null) s.renewFiles() else Store.book(b.id)?.let(::load)
    }
    /** The book is taken off the list or deleted: nothing of it stays in the player. */
    fun close(id: Int) {
        if (Prefs.last == id) Prefs.last = 0
        if (book?.id != id) return
        PlayService.live?.let { it.save(); it.forget() }
        book = null; PlayerWidget.refresh()
    }

    /** The file and the place in it. */
    fun at(ms: Long): Pair<Int, Long> {
        // A file of unknown length takes no room: only its very beginning can be pointed at.
        val i = tracks.indexOfFirst { ms < it.start + it.ms || it.ms <= 0 && ms <= it.start }.let { if (it < 0) tracks.lastIndex.coerceAtLeast(0) else it }
        return i to (ms - (tracks.getOrNull(i)?.start ?: 0)).coerceAtLeast(0)
    }
    /** Where to start the player. */
    fun saved(): Pair<Int, Long> {
        val b = book ?: return 0 to 0L
        val (path, ms) = Store.saved(b.id) ?: return at(pos)
        val i = tracks.indexOfFirst { it.path == path }
        return if (b.done || i < 0) at(pos) else i to ms
    }
    /** "Глава 5, 2:10": the same words for a place everywhere. */
    fun name(ms: Long): String {
        val c = chapters.getOrNull(chapterAt(ms))
        return if (chapters.size > 1 && c != null) "${c.title}, ${clock(ms - c.start)}" else clock(ms)
    }
    /** "Глава 14 из 32"; a chapter with a name of its own goes by its name. */
    fun chapterName(ms: Long = pos): String {
        val i = chapterAt(ms); val t = chapters.getOrNull(i)?.title ?: return ""
        return if (t == "Глава ${i + 1}") "$t из ${chapters.size}" else t
    }
    fun chapterAt(ms: Long) = chapters.indexOfLast { it.start <= ms }.coerceAtLeast(0)

    private var link: ListenableFuture<MediaController>? = null
    /** Runs [act] when the service is up; the first call starts it. */
    fun with(act: PlayService.() -> Unit) {
        away = false
        PlayService.live?.let { it.act(); return }
        link?.let { MediaController.releaseFuture(it) }
        val f = MediaController.Builder(App.ctx, SessionToken(App.ctx, ComponentName(App.ctx, PlayService::class.java))).buildAsync()
        link = f
        f.addListener({
            runCatching { f.get() }.onFailure { Diag.e("Служба не запустилась", it) }
            PlayService.live?.act()
            if (away) unbind()
        }, ContextCompat.getMainExecutor(App.ctx))
    }
    /** The screen is gone: the service may close itself when nothing plays. */
    fun unbind() {
        away = true
        // "Play" and at once the screen off: the service is still starting, let it hear the order first.
        val l = link?.takeIf { it.isDone } ?: return
        MediaController.releaseFuture(l); link = null
    }
    private var away = false

    fun open(id: Int, play: Boolean = true, then: () -> Unit = {}) = with { open(id, play); then() }
    /** Works for the last book too, when the service sleeps. */
    fun act(does: PlayService.() -> Unit) { val id = book?.id ?: return; with { open(id, false); does() } }

    fun setSound(speed: Float? = null, boost: Int? = null, silence: Boolean? = null, tone: Voice? = null) {
        val b = book ?: return
        Store.sound(b.id, speed ?: b.speed, boost ?: b.boost, silence ?: b.silence, tone ?: b.tone)
        book = Store.book(b.id)
        if (speed != null) this.speed = if (speed > 0) speed else Prefs.speed
        PlayService.live?.sound()
    }
}
