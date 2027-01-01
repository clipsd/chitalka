// MainActivity.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.core.content.IntentCompat

enum class Screen { BOOKS, PLAYER, SETTINGS, FOLDERS, HIDDEN, STATS, SKIPS, SOUND, TIMER, HEADPHONES, LOOK, PLACES, UPDATES, ABOUT }

class MainActivity : ComponentActivity() {
    /** The way that led here, the open screen is the last: "back" always returns to where the person came from. */
    private var way by mutableStateOf(listOf(Screen.BOOKS))
    private var deeper by mutableStateOf(true)
    private var incoming by mutableStateOf<List<Uri>>(emptyList())

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        saved?.getStringArrayList("way")?.let { l -> way = l.map(Screen::valueOf) }
        if (saved == null) { if (Play.playing) way = listOf(Screen.BOOKS, Screen.PLAYER); take(intent) }
        else incoming = androidx.core.os.BundleCompat.getParcelableArrayList(saved, "incoming", Uri::class.java).orEmpty()
        Library.reload() // before the first frame, otherwise it says for a moment that there are no books
        setContent {
            AppTheme {
                // The player has light letters in both themes.
                val dark = isDark() || way.last() == Screen.PLAYER && Prefs.tinted
                LaunchedEffect(dark) {
                    val clear = android.graphics.Color.TRANSPARENT
                    val s = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                    enableEdgeToEdge(s, s)
                }
                val back = MaterialTheme.colorScheme.background
                SideEffect { window.decorView.setBackgroundColor(back.toArgb()) }
                val kept = rememberSaveableStateHolder()
                val go = { x: Screen -> if (way.last() != x) { deeper = true; way = way - x + x } }
                val leave = { if (way.size > 1) { deeper = false; kept.removeState(way.last()); way = way.dropLast(1) } }
                Surface(color = back) {
                    AnimatedContent(way.last(), transitionSpec = {
                        val time = tween<Float>(180); val slide = tween<IntOffset>(260)
                        // The player comes from the bottom, where its strip lies; the settings come from the right.
                        if (Screen.PLAYER in listOf(initialState, targetState) && Screen.BOOKS in listOf(initialState, targetState)) {
                            if (deeper) slideInVertically(slide) { it / 3 } + fadeIn(time) togetherWith fadeOut(time)
                            else (fadeIn(time) togetherWith slideOutVertically(slide) { it / 3 } + fadeOut(time)).apply { targetContentZIndex = -1f }
                        } else {
                            val side = if (deeper) 1 else -1
                            slideInHorizontally(slide) { side * it / 5 } + fadeIn(time) togetherWith slideOutHorizontally(slide) { -side * it / 5 } + fadeOut(time)
                        }
                    }, label = "screen") { x ->
                        kept.SaveableStateProvider(x) {
                            when (x) {
                                Screen.BOOKS -> BooksScreen(incoming, { incoming = it }, go)
                                Screen.PLAYER -> PlayerScreen(leave, go)
                                Screen.SETTINGS -> SettingsScreen(leave, go)
                                Screen.FOLDERS -> FoldersScreen(leave)
                                Screen.HIDDEN -> HiddenScreen(leave)
                                Screen.STATS -> StatsScreen(leave)
                                Screen.SKIPS -> SkipsScreen(leave)
                                Screen.SOUND -> SoundScreen(leave)
                                Screen.TIMER -> TimerScreen(leave)
                                Screen.HEADPHONES -> HeadphonesScreen(leave)
                                Screen.LOOK -> LookScreen(leave)
                                Screen.PLACES -> PlacesScreen(leave)
                                Screen.UPDATES -> UpdatesScreen(leave)
                                Screen.ABOUT -> AboutScreen(leave)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Update.glance()
        Library.scan(); Library.scan(deep = true) // what is known at once, then what has just been copied
        if (Play.book == null) Store.book(Prefs.last)?.let { Play.load(it) }
        else if (PlayService.live == null) Store.book(Play.book!!.id)?.let { Play.load(it) } // the widget may have moved the place
    }
    override fun onStop() { super.onStop(); Play.unbind() }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putStringArrayList("way", ArrayList(way.map { it.name })); out.putParcelableArrayList("incoming", ArrayList(incoming)) }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); take(i) }

    private fun take(i: Intent) {
        if (i.getBooleanExtra("player", false)) { way = listOf(Screen.BOOKS, Screen.PLAYER); return }
        val l = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        // Only what other programs share: a path to a file of this app itself is not accepted.
        incoming = l.filter { it.scheme == "content" }
        way = listOf(Screen.BOOKS)
    }
}
