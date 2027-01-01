// PlayService.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaButtonReceiver
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Plays the book. Lives without the screen: Android keeps the service while the sound goes on, and the buttons of the
 * headphones, the lock screen and the widget all come here.
 */
class PlayService : MediaSessionService() {
    private lateinit var exo: ExoPlayer
    private lateinit var player: BookPlayer
    private lateinit var session: MediaSession
    private val hand = Handler(Looper.getMainLooper())
    private var louder: LoudnessEnhancer? = null
    private var voice: Equalizer? = null
    private var art: ByteArray? = null
    private var shownChapter = -1

    override fun onCreate() {
        super.onCreate()
        // Old mp3 books often have no exact table of places inside: the file is then counted through, or "the same place" would be a minute away.
        val files = DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING).setConstantBitrateSeekingEnabled(true)
        exo = ExoPlayer.Builder(this, DefaultMediaSourceFactory(this, TrueLength(files)))
            // Speech: a call or the voice of a navigator pauses the book, not just makes it quieter.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        exo.audioSessionId = getSystemService(AudioManager::class.java).generateAudioSessionId()
        exo.addListener(events)
        player = BookPlayer()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra("player", true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setCallback(Callback()).setSessionActivity(open).setMediaButtonPreferences(buttons()).build()
        // Killed while playing, the service comes back by itself and nobody asks it for the session. Without this line the
        // book then plays without a notification, and Android stops it a minute after the screen goes off.
        addSession(session)
        live = this
        restoreTimer()
        Diag.i("Служба запущена")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) { save(); super.onTaskRemoved(rootIntent) }

    override fun onDestroy() {
        save(); hand.removeCallbacksAndMessages(null); stopShake()
        live = null
        Play.playing = false
        louder?.release(); voice?.release()
        session.release(); exo.release()
        PlayerWidget.refresh()
        Diag.i("Служба закрыта")
        super.onDestroy()
    }

    // The book

    fun open(id: Int, play: Boolean) {
        if (Play.book?.id == id && exo.mediaItemCount > 0) { if (play) player.play(); return }
        save()
        val b = Store.book(id) ?: return
        val items = attach(b)
        val at = Play.saved()
        exo.setMediaItems(items, at.first, at.second)
        if (Play.timer > 0 && timerBook != b.id) { if (Play.timerChapter) startChapterTimer() else { note(Why.TIMER); timerBook = b.id; keepTimer() } }
        exo.prepare()
        exo.playWhenReady = false
        if (play) player.play()
        refresh()
    }

    /** Makes [b] the current book and gives its files. */
    private fun attach(b: Book): List<MediaItem> {
        pausedAt = 0; placed = false // the sleep timer goes on: another book before sleep must not play till morning
        Play.load(b)
        Prefs.last = b.id
        dress()
        shownChapter = -1
        sound()
        return items()
    }

    /** The picture for the notification and the lock screen: made aside, the sound does not wait for it. */
    fun dress() {
        val b = Play.book ?: return
        if (artOf != b.id) art = null
        artOf = b.id
        Library.scope.launch {
            val pic = withContext(Dispatchers.IO) { runCatching { Cover.jpeg(b) }.getOrNull() }
            if (live === this@PlayService && Play.book?.id == b.id) { art = pic; player.renew() }
        }
    }
    private var artOf = 0

    /** The same book with other lengths or addresses of files: goes on from the same place. */
    fun renewFiles() {
        val b = Play.book ?: return
        val path = Play.tracks.getOrNull(exo.currentMediaItemIndex)?.path; val ms = exo.currentPosition
        val loaded = exo.mediaItemCount > 0
        val before = Play.before; val error = Play.error
        Play.load(Store.book(b.id) ?: return)
        Play.before = before; Play.error = error
        if (!loaded) return
        Store.place(Play.tracks, path, ms)?.let { Play.pos = it }
        val (i, at) = Play.tracks.indexOfFirst { it.path == path }.let { if (it < 0) Play.saved() else it to ms } // the file may have got a new name
        shownChapter = -1
        exo.setMediaItems(items(), i, at); exo.prepare()
        Diag.i("Файлы книги обновлены")
    }

    private fun items() = Play.tracks.map { MediaItem.Builder().setMediaId(it.path).setUri(it.uri).build() }

    /** Drops the files of the current book without saving the place: it has just been set by hand. */
    fun forget() { exo.pause(); stopTimer(); exo.stop(); exo.clearMediaItems(); pausedAt = 0; placed = false; shownChapter = -1 }
    val loaded get() = exo.mediaItemCount > 0

    /** Speed, pauses and loudness of the current book. */
    fun sound() {
        val b = Play.book ?: return
        exo.playbackParameters = PlaybackParameters(if (b.speed > 0) b.speed else Prefs.speed)
        exo.skipSilenceEnabled = b.silence ?: Prefs.silence
        try {
            if (b.boost > 0 && louder == null) louder = LoudnessEnhancer(exo.audioSessionId)
            louder?.setTargetGain(b.boost * 100)
            louder?.enabled = b.boost > 0
        } catch (e: Exception) { Diag.w("Усиление звука недоступно", e); Library.message = "Телефон не дал сделать громче" }
        try {
            if (b.tone != Voice.PLAIN && voice == null) voice = Equalizer(0, exo.audioSessionId)
            voice?.let { q ->
                val (low, high) = q.bandLevelRange.let { it[0].toInt() to it[1].toInt() }
                for (i in 0 until q.numberOfBands) q.setBandLevel(i.toShort(), tone(b.tone, q.getCenterFreq(i.toShort()) / 1000).coerceIn(low, high).toShort())
                q.enabled = b.tone != Voice.PLAIN
            }
        } catch (e: Exception) { Diag.w("Настройка голоса недоступна", e); Library.message = "Телефон не дал изменить голос" }
    }
    /** Hundredths of dB for a frequency: consonants live at 2 to 6 kHz, the boom of a room below 250 Hz. */
    private fun tone(t: Voice, hz: Int) = when (t) {
        Voice.PLAIN -> 0
        Voice.CLEAR -> when { hz < 250 -> -500; hz < 700 -> -150; hz < 1500 -> 100; hz < 7000 -> 500; else -> 200 }
        Voice.SOFT -> when { hz < 250 -> 200; hz < 1500 -> 0; hz < 7000 -> -350; else -> -700 }
    }

    /** Leaves a trace of where the listener was. */
    private fun note(why: Why) {
        val t = Play.tracks.getOrNull(exo.currentMediaItemIndex) ?: return
        if (exo.mediaItemCount > 0 && Play.book?.done == false) Store.past(Play.book!!.id, t, exo.currentPosition.coerceAtLeast(0), why)
    }

    /** A bookmark without looking at the screen: a short beep says that it is there. */
    fun mark() {
        val t = Play.tracks.getOrNull(exo.currentMediaItemIndex) ?: return
        Store.addMark(Play.book?.id ?: return, t, exo.currentPosition.coerceAtLeast(0), "")
        runCatching { val g = ToneGenerator(AudioManager.STREAM_MUSIC, 45); g.startTone(ToneGenerator.TONE_PROP_BEEP, 120); hand.postDelayed({ g.release() }, 400) }
    }

    private fun here(): Long = Play.tracks.getOrNull(exo.currentMediaItemIndex)?.let { it.start + exo.currentPosition.coerceIn(0, if (it.ms > 0) it.ms else Long.MAX_VALUE) } ?: 0

    fun save() {
        val b = Play.book ?: return
        if (exo.mediaItemCount == 0 || b.done) return
        val t = Play.tracks.getOrNull(exo.currentMediaItemIndex) ?: return
        Store.savePlace(b.id, t, exo.currentPosition.coerceAtLeast(0))
    }

    /** To a place in the book. [remember]: a far jump, offer the way back. */
    fun seek(to: Long, remember: Boolean = false) {
        if (Play.tracks.isEmpty()) return
        if (remember) {
            // Several jumps in a row are one search: the way back leads to where it began.
            val now = SystemClock.elapsedRealtime()
            if (Play.before == null || now - Play.beforeAt > 10_000) { Play.before = here(); note(Why.JUMP) }
            Play.beforeAt = now; Play.slept = null
        }
        val (i, ms) = Play.at(to.coerceIn(0, Play.total))
        if (Play.timerChapter) {
            // A far jump moves the end of the timer along; ten seconds back do not.
            val old = Play.chapterAt(here()); val new = Play.chapterAt(to)
            Play.stopChapter = if (remember) new + (Play.stopChapter - old).coerceAtLeast(0) else maxOf(Play.stopChapter, new)
        }
        // Listened to the end, then went back: the book is being read again, from here.
        Play.book?.let { if (it.done) { Store.setDone(it.id, false); Play.book = Store.book(it.id) } }
        if (!exo.playWhenReady) placed = true
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
        exo.seekTo(i, ms)
        save(); refresh()
    }
    /** Forward: not over the end, or the book would be marked as read by one press. */
    fun skip(sec: Int) = shift(sec * 1000L)
    private fun shift(ms: Long) {
        // The length of the file is not known yet: places after it are not known either, so only inside the file.
        if ((Play.tracks.getOrNull(exo.currentMediaItemIndex) ?: return).ms <= 0) {
            if (!exo.playWhenReady) placed = true
            exo.seekTo((exo.currentPosition + ms).coerceAtLeast(0)); save(); refresh()
        } else seek((here() + ms).coerceAtMost(maxOf(here(), Play.total - 2000)))
    }
    fun chapter(step: Int) {
        val i = Play.chapterAt(here())
        val c = Play.chapters.getOrNull(i) ?: return
        val to = if (step > 0) Play.chapters.getOrNull(i + 1)?.start ?: return
            else if (here() - c.start > 4000 || i == 0) c.start else Play.chapters[i - 1].start
        seek(to, true)
    }
    fun toggle() {
        if (Play.book?.done == true) { Play.book?.let { Store.setDone(it.id, false); Play.book = Store.book(it.id) }; exo.seekTo(0, 0); placed = true; player.play(); return }
        // The voice of a navigator holds the sound, the screen says "pause": the press means "play".
        if (exo.playWhenReady && exo.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) { exo.pause(); player.play(); return }
        if (exo.playWhenReady && exo.playbackState != Player.STATE_ENDED && exo.playbackState != Player.STATE_IDLE) player.pause() else player.play()
    }
    fun pause() = player.pause()
    fun resume() = player.play()

    private var pausedAt = 0L
    /** The place was chosen by hand during the pause: play exactly from it. */
    private var placed = false
    private var counted = 0L
    private var lastTick = 0L

    private val events = object : Player.Listener {
        override fun onEvents(p: Player, e: Player.Events) {
            watch(); refresh()
            // The phone did not know the length of the file, the player does.
            val t = Play.tracks.getOrNull(exo.currentMediaItemIndex)
            if (t != null && t.ms <= 0 && exo.playbackState == Player.STATE_READY && exo.duration > 0 && Store.learned(t.path, exo.duration)) Library.scan()
        }
        override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) {
            Diag.i(if (on) "Слушаем" else "Пауза, причина $reason")
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) save()
        }
        override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) finish() }
        override fun onPlayerError(e: PlaybackException) {
            Diag.e("Файл не играет: ${e.errorCodeName}", e)
            val bad = Play.tracks.getOrNull(exo.currentMediaItemIndex)?.name ?: ""
            Play.error = "Файл «$bad» не читается: повреждён или удалён"
            save()
            exo.pause() // or the next press would be taken for "pause"
        }
    }

    /** Loading after a jump is not a pause: the book goes on, only a call or a button stops it. */
    private fun watch() {
        val on = exo.playWhenReady && exo.playbackState in setOf(Player.STATE_BUFFERING, Player.STATE_READY) && exo.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
        if (on == Play.playing) return
        Play.playing = on
        hand.removeCallbacks(tick)
        if (on) { playedFor = 0; lastTick = SystemClock.elapsedRealtime(); Play.error = null; hand.postDelayed(tick, 500) } else { save(); if (!sleeping) { stopShake(); if (!exo.playWhenReady) note(Why.PAUSE) }; pausedAt = System.currentTimeMillis(); keepTimer(); flush() }
        Library.reload(); PlayerWidget.refresh()
    }

    private fun finish() {
        val b = Play.book ?: return
        if (exo.mediaItemCount == 0) return // an empty player also says "ended"
        stopTimer(); exo.pause()
        Store.setDone(b.id, true)
        Play.book = Store.book(b.id)
        Library.reload(); PlayerWidget.refresh()
        Diag.i("Книга дослушана")
    }

    private var ticks = 0
    private var playedFor = 0L
    private var sleeping = false
    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime(); val dt = now - lastTick; lastTick = now
            if (exo.isPlaying) { counted += dt; playedFor += dt }
            if (playedFor > 90_000 && Play.slept != null) Play.slept = null // awake and listening on
            refresh(); if (exo.isPlaying) runTimer(dt)
            if (++ticks % 10 == 0) save()
            if (ticks % 1200 == 0) note(Why.GOING)
            if (ticks % 40 == 0) nightTimer()
            if (ticks % 60 == 0) { flush(); PlayerWidget.refresh() }
            if (Play.playing) hand.postDelayed(this, 500)
        }
    }
    private fun flush() { val s = (counted / 1000).toInt(); if (s > 0) { Store.listened(s); counted -= s * 1000L } }

    private fun refresh() {
        if (exo.mediaItemCount == 0 || Play.tracks.isEmpty()) return
        if (Play.book?.done != true) Play.pos = here()
        Play.speed = exo.playbackParameters.speed
        val c = Play.chapterAt(Play.pos)
        if (c != shownChapter) { shownChapter = c; player.renew(); PlayerWidget.refresh() }
    }

    // Sleep timer

    /** What a shake does: the same timer once more. */
    private var again: (() -> Unit)? = null
    private var timerBook = 0
    private var shakeUntil = 0L

    fun startTimer(ms: Long) { stopTimer(); again = { startTimer(ms) }; Play.timer = ms; timerSet(); Diag.i("Таймер сна: ${ms / 60_000} мин") }
    /** To the end of this chapter, or of the one [more] chapters later. */
    fun startChapterTimer(more: Int = 0) {
        stopTimer()
        val n = (Play.chapterAt(here()) + more).coerceAtMost(Play.chapters.lastIndex)
        Play.timer = (((Play.chapters.getOrNull(n) ?: return).end - here()) / exo.playbackParameters.speed).toLong().coerceAtLeast(1)
        Play.stopChapter = n; Play.timerChapter = true; timerSet()
        again = { startChapterTimer(if (Play.playing) 1 else 0) }
    }
    private fun timerSet() { timerBook = Play.book?.id ?: 0; note(Why.TIMER); keepTimer() }

    /** A pause may be long enough for the phone to close the app; the timer must not be lost, or the book plays till morning. */
    private fun keepTimer() {
        val s = if (Play.timer > 0) listOf(Play.timer, Play.stopChapter, timerBook, System.currentTimeMillis()).joinToString(";") else ""
        if (s != Prefs.kept) Prefs.kept = s
    }
    private fun restoreTimer() {
        val k = Prefs.kept.split(';').mapNotNull { it.toLongOrNull() }
        if (k.size != 4 || System.currentTimeMillis() - k[3] > OLD_TIMER) { stopTimer(); return }
        Play.timer = k[0]; Play.stopChapter = k[1].toInt(); Play.timerChapter = k[1] >= 0; timerBook = k[2].toInt()
        again = if (Play.timerChapter) ({ startChapterTimer(if (Play.playing) 1 else 0) }) else ({ startTimer(Prefs.timer * 60_000L) })
    }

    private fun nightTimer() {
        if (!Prefs.night || Play.timer != 0L || !atNight(LocalDateTime.now().hour, Prefs.nightFrom)) return
        if (System.currentTimeMillis() / 1000 > Prefs.nightOff) startTimer(Prefs.nightMin * 60_000L)
    }
    fun addTime(ms: Long) { if (Play.timerChapter) startTimer(Play.timer + ms) else { Play.timer += ms; exo.volume = 1f; stopShake(); keepTimer() } }
    fun stopTimer() { Play.timer = 0; Play.timerChapter = false; Play.stopChapter = -1; again = null; exo.volume = 1f; stopShake(); keepTimer() }

    private fun runTimer(dt: Long) {
        if (Play.timer <= 0) return
        if (Play.timerChapter) {
            val now = here(); val to = Play.chapters.getOrNull(Play.stopChapter.coerceAtMost(Play.chapters.lastIndex))?.end ?: return
            Play.timer = ((to - now) / exo.playbackParameters.speed).toLong().coerceAtLeast(1)
            if (to > now && Play.timer <= 60_000 && Prefs.shake) startShake()
            if (now >= to - 400) { sleep(); if (to < Play.total) seek(to) }
            return
        }
        Play.timer = maxOf(0, Play.timer - dt)
        exo.volume = if (Prefs.fade) (Play.timer / FADE.toFloat()).coerceIn(.05f, 1f) else 1f
        if (Play.timer in 1..60_000 && Prefs.shake) startShake()
        if (Play.timer == 0L) { val quiet = Prefs.fade; sleep(); if (quiet) skip(-(FADE / 1000).toInt()) }
    }

    private fun sleep() {
        val more = again
        sleeping = true; exo.pause(); watch(); sleeping = false
        stopTimer(); note(Why.SLEEP); Play.findSlept()
        Diag.i("Таймер сна остановил книгу")
        // Not asleep yet: for one more minute a shake brings the book back.
        if (more != null && Prefs.shake) {
            again = more; shakeUntil = SystemClock.elapsedRealtime() + 60_000
            getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "chitalka:shake").acquire(60_000)
            startShake(); hand.postDelayed(shakeOver, 60_000)
        }
    }
    private val shakeOver = Runnable { if (!Play.playing) stopShake() }

    private var shaking = false
    private var lastJolt = 0L
    private val shake = object : SensorEventListener {
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        override fun onSensorChanged(e: SensorEvent) {
            val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / SensorManager.GRAVITY_EARTH
            if (g < 1.9f) return
            val now = SystemClock.elapsedRealtime(); val gap = now - lastJolt
            if (gap < 120) return
            lastJolt = now
            val more = again
            if (gap > 900 || more == null) return // one knock is not a shake
            Diag.i("Встряхнули: таймер заново"); Play.slept = null
            more()
            if (!exo.playWhenReady && now < shakeUntil) player.play()
        }
    }
    private fun startShake() {
        if (shaking) return
        val m = getSystemService(SensorManager::class.java)
        shaking = m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { m.registerListener(shake, it, SensorManager.SENSOR_DELAY_UI) } == true
    }
    private fun stopShake() { hand.removeCallbacks(shakeOver); if (shaking) getSystemService(SensorManager::class.java).unregisterListener(shake); shaking = false }

    // Buttons outside the app

    private fun buttons(): List<CommandButton> {
        val b = when (Prefs.back) { 5 -> CommandButton.ICON_SKIP_BACK_5; 10 -> CommandButton.ICON_SKIP_BACK_10; 15 -> CommandButton.ICON_SKIP_BACK_15; 30 -> CommandButton.ICON_SKIP_BACK_30; else -> CommandButton.ICON_SKIP_BACK }
        val f = when (Prefs.forward) { 5 -> CommandButton.ICON_SKIP_FORWARD_5; 10 -> CommandButton.ICON_SKIP_FORWARD_10; 15 -> CommandButton.ICON_SKIP_FORWARD_15; 30 -> CommandButton.ICON_SKIP_FORWARD_30; else -> CommandButton.ICON_SKIP_FORWARD }
        return listOf(
            CommandButton.Builder(b).setPlayerCommand(Player.COMMAND_SEEK_BACK).setDisplayName("Назад на ${Prefs.back} с").setSlots(CommandButton.SLOT_BACK).build(),
            CommandButton.Builder(f).setPlayerCommand(Player.COMMAND_SEEK_FORWARD).setDisplayName("Вперёд на ${Prefs.forward} с").setSlots(CommandButton.SLOT_FORWARD).build(),
        )
    }
    fun renewButtons() { session.setMediaButtonPreferences(buttons()); player.renew() }

    private fun headNext(step: Int) = when (if (step > 0) Prefs.headNext else Prefs.headPrev) {
        Head.FORWARD -> skip(Prefs.forward); Head.BACK -> skip(-Prefs.back)
        Head.NEXT -> chapter(1); Head.PREV -> chapter(-1); Head.MARK -> mark()
    }

    private inner class Callback : MediaSession.Callback {
        override fun onConnectAsync(s: MediaSession, c: MediaSession.ControllerInfo): ListenableFuture<MediaSession.ConnectionResult> {
            val r = MediaSession.ConnectionResult.AcceptedResultBuilder(s, c)
            // The curtain and the lock screen have room for three buttons: back, play, forward.
            // "Next" stays allowed: two presses of a headset with one button come as "next".
            if (s.isMediaNotificationController(c)) r.setMediaButtonPreferences(buttons())
            return Futures.immediateFuture(r.build())
        }

        /** Two taps on the Huawei headphones come as play or pause and are served by the library; three taps come as "next track". */
        override fun onMediaButtonEvent(s: MediaSession, c: MediaSession.ControllerInfo, intent: Intent): Boolean {
            val e = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return false
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                Diag.i("Кнопка ${KeyEvent.keyCodeToString(e.keyCode)}")
                Play.keys.add(0, System.currentTimeMillis() to e.keyCode); if (Play.keys.size > 5) Play.keys.removeAt(5)
            }
            if (Play.testing) return true // the screen that checks the headphones only shows what has come
            val step = when (e.keyCode) { KeyEvent.KEYCODE_MEDIA_NEXT -> 1; KeyEvent.KEYCODE_MEDIA_PREVIOUS -> -1; else -> return false }
            if (e.action != KeyEvent.ACTION_DOWN || e.repeatCount > 0) return true
            if (exo.mediaItemCount == 0) open(Prefs.last, false)
            if (exo.mediaItemCount > 0) headNext(step)
            return true
        }

        /** The button was pressed while the app was closed. */
        override fun onPlaybackResumption(s: MediaSession, c: MediaSession.ControllerInfo, isForPlayback: Boolean): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val last = Store.book(Prefs.last) ?: return Futures.immediateFailedFuture(IllegalStateException("no last book"))
            val b = if (last.done) nextBook(last, Store.books()) ?: last else last
            if (!isForPlayback) {
                val m = MediaMetadata.Builder().setTitle(b.title).setArtist(b.author).setArtworkData(runCatching { Cover.jpeg(b) }.getOrNull(), MediaMetadata.PICTURE_TYPE_FRONT_COVER).build()
                return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(listOf(MediaItem.Builder().setMediaId("last").setMediaMetadata(m).build()), 0, 0))
            }
            val items = attach(b); val at = Play.saved()
            Diag.i("Продолжаем по кнопке")
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(items, at.first, at.second))
        }

        /** Another program may ask to play something of its own; this one plays only its books. */
        override fun onAddMediaItems(s: MediaSession, c: MediaSession.ControllerInfo, items: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFailedFuture(UnsupportedOperationException())
    }

    /** What the phone and the headphones see: the book, not separate files. */
    private inner class BookPlayer : ForwardingSimpleBasePlayer(exo) {
        fun renew() = invalidateState()
        override fun getState(): State {
            val s = super.getState()
            val b = Play.book ?: return s
            val c = Play.chapters.getOrNull(Play.chapterAt(Play.pos))
            val m = MediaMetadata.Builder().setTitle(if (Play.chapters.size > 1) c?.title ?: b.title else b.title).setAlbumTitle(b.title)
                .setArtist(if (Play.chapters.size > 1) b.title else b.author).setArtworkData(art, MediaMetadata.PICTURE_TYPE_FRONT_COVER).setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER).build()
            val u = s.buildUpon().setSeekBackIncrementMs(Prefs.back * 1000L).setSeekForwardIncrementMs(Prefs.forward * 1000L)
            if (!s.timeline.isEmpty) u.setPlaylist(s.timeline, s.currentTracks, m)
            return u.build()
        }
        /** A key of the headphones prepares the player first. An empty one would at once be at its end, and the book would be taken for a finished one. */
        override fun handlePrepare(): ListenableFuture<*> = if (exo.mediaItemCount == 0) Futures.immediateVoidFuture() else super.handlePrepare()
        override fun handleSetPlayWhenReady(on: Boolean): ListenableFuture<*> {
            // The service came back by itself after the app had been closed by force: the key comes straight here, with no book in the player.
            if (on && exo.mediaItemCount == 0) { hand.post { open(Prefs.last, true) }; return Futures.immediateVoidFuture() }
            if (on && !exo.playWhenReady) {
                val b = Play.book
                // The book is over and a button outside the screen is pressed: go on with the next one.
                if (b?.done == true) nextBook(b, Store.books())?.let { n -> hand.post { open(n.id, true) }; return Futures.immediateVoidFuture() }
                if (b?.done == true) { Store.setDone(b.id, false); Play.book = Store.book(b.id); exo.seekTo(0, 0) }
                else if (placed) { if (exo.playbackState == Player.STATE_IDLE) exo.prepare() }
                else {
                    if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
                    val since = if (pausedAt > 0) pausedAt else b?.played ?: 0
                    val back = if (since > 0) rewindAfter(System.currentTimeMillis() - since, Prefs.rewind) else 0
                    if (back > 0 && here() > 0) shift(-back.toLong())
                }
                // Goes on by a button: the minute of waiting for a shake is over.
                placed = false
                // The timer of yesterday has nothing to do with this morning.
                if (Play.timer > 0 && pausedAt > 0 && System.currentTimeMillis() - pausedAt > OLD_TIMER) stopTimer()
                if (Play.timer == 0L) { stopShake(); again = null }
                nightTimer()
            }
            return super.handleSetPlayWhenReady(on)
        }
        override fun handleSeek(index: Int, ms: Long, command: Int): ListenableFuture<*> {
            when (command) {
                Player.COMMAND_SEEK_BACK -> skip(-Prefs.back)
                Player.COMMAND_SEEK_FORWARD -> skip(Prefs.forward)
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> headNext(1)
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> headNext(-1)
                // The slider of the lock screen: the same rules as for the slider of the app.
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_MEDIA_ITEM -> {
                    val t = Play.tracks.getOrNull(if (index == C.INDEX_UNSET) exo.currentMediaItemIndex else index)
                    if (t == null || t.ms <= 0 || ms == C.TIME_UNSET || exo.mediaItemCount == 0) return super.handleSeek(index, ms, command)
                    seek((t.start + ms).coerceAtMost(maxOf(here(), Play.total - 2000)), true)
                }
                else -> return super.handleSeek(index, ms, command)
            }
            return Futures.immediateVoidFuture()
        }
    }

    companion object {
        private const val FADE = 30_000L
        private const val OLD_TIMER = 3 * 3_600_000L
        /** The running service: the screens are in the same process and speak to it directly. */
        var live: PlayService? = null
            private set

        /** By the button "off", also when the service is closed: tonight the timer does not start by itself any more. */
        fun offTimer() {
            val s = live
            if (s != null) s.stopTimer() else { Play.timer = 0; Play.timerChapter = false; Play.stopChapter = -1; Prefs.kept = "" }
            val now = LocalDateTime.now()
            if (atNight(now.hour, Prefs.nightFrom)) Prefs.nightOff = now.toLocalDate().plusDays(if (now.hour < 6) 0 else 1).atTime(6, 0).atZone(ZoneId.systemDefault()).toEpochSecond().toInt()
        }
    }
}

/** The button of the headphones or of the widget when the app is closed. Nothing to play: Android closes with an error a service that was started for sound and is silent. */
class PressReceiver : MediaButtonReceiver() {
    override fun shouldStartForegroundService(context: Context, intent: Intent) = Store.playable(Prefs.last) && Library.allowed()
}

/** Reads the setting of the widget's buttons: back or forward, also when the service is closed. */
class SkipReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val sec = if (i.action == "back") -Prefs.back else Prefs.forward
        val s = PlayService.live
        if (s != null && s.loaded) { s.skip(sec); PlayerWidget.refresh(); return }
        val b = Store.book(Prefs.last)?.takeIf { !it.done } ?: return
        val t = Store.tracks(b.id); val to = (b.pos + sec * 1000L).coerceIn(0, b.total)
        (t.lastOrNull { it.start <= to } ?: return).let { Store.savePlace(b.id, it, to - it.start) }
        if (Play.book?.id == b.id) Store.book(b.id)?.let(Play::load) // the app is open, its picture of the place is old
        PlayerWidget.refresh()
    }
}
