// PlayerScreen.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.content.res.Configuration
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import java.time.LocalDate
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Open { SPEED, TIMER, MARKS, CHAPTERS, PLACE, MORE }

/** The round arrow with the number of seconds inside. */
@Composable
fun SkipButton(sec: Int, side: Int, onClick: () -> Unit) =
    IconButton(felt(onClick), Modifier.size(side.dp).semantics { contentDescription = if (sec < 0) "Назад на ${-sec} секунд" else "Вперёд на $sec секунд" }) {
        Box(contentAlignment = Alignment.Center) {
            Ic(if (sec < 0) R.drawable.ic_back else R.drawable.ic_fwd, null, size = (side * .74f).dp)
            Text("${abs(sec)}", Modifier.padding(top = (side * .07f).dp).clearAndSetSemantics {}, fontSize = with(LocalDensity.current) { (side * .19f).dp.toSp() }, fontWeight = FontWeight.Bold)
        }
    }

/** The player in the colour of the cover, together with all its sheets. */
@Composable
fun PlayerScreen(back: () -> Unit, go: (Screen) -> Unit) {
    BackHandler(onBack = back)
    val b = Play.book
    LaunchedEffect(b == null) { if (b == null) back() }
    if (b == null) return
    val t = rememberTint(b)
    if (Prefs.tinted) BookTheme(t) { Player(b, t, back, go) } else Player(b, t, back, go)
}

@Composable
private fun Player(b: Book, t: Tint, back: () -> Unit, go: (Screen) -> Unit) {
    var open by rememberSaveable { mutableStateOf<Open?>(null) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var pulled by remember { mutableFloatStateOf(0f) }
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // Very large letters leave no room for the cover: then the screen scrolls.
    val large = LocalDensity.current.fontScale > 1.5f
    val snack = remember { SnackbarHostState() }
    Messages(snack)
    // The cover pulled down closes the player, as in the other players of the phone.
    val pull = Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(onDragEnd = { if (pulled > 90.dp.toPx()) back() else pulled = 0f }, onDragCancel = { pulled = 0f }) { c, d -> c.consume(); pulled = (pulled + d).coerceAtLeast(0f) }
    }
    Scaffold(
        Modifier.graphicsLayer { translationY = pulled }.then(if (Prefs.tinted) Modifier.background(bookPaper(t)) else Modifier).then(if (locked) Modifier.clearAndSetSemantics {} else Modifier),
        containerColor = if (Prefs.tinted) Color.Transparent else MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            // On its side the phone has no height for the name under the bar.
            TopAppBar({
                if (wide) Column {
                    Text(glued(b.title), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (b.author.isNotEmpty()) Text(b.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }, expandedHeight = 52.dp, navigationIcon = { IconButton(back) { Ic(R.drawable.ic_down, "К списку книг", size = 28.dp) } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent), actions = {
                IconButton({ locked = true }) { Ic(R.drawable.ic_lock, "Закрыть экран от случайных касаний") }
                IconButton({ open = Open.MORE }) { Ic(R.drawable.ic_more, "Действия с книгой") }
            })
        },
    ) { pad ->
        val under: @Composable ColumnScope.() -> Unit = {
            if (!wide) Names(b)
            Play.error?.let { Text(it, Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.error) }
            if (b.done) Finished(b) { open = Open.PLACE } else Place(wide, { open = Open.CHAPTERS }) { open = Open.PLACE }
            Controls(wide)
        }
        if (wide) Row(Modifier.fillMaxSize().padding(pad).padding(start = 24.dp, end = 24.dp, bottom = 10.dp), Arrangement.spacedBy(30.dp), Alignment.CenterVertically) {
            Box(Modifier.weight(.6f, false).fillMaxHeight(.94f).aspectRatio(1f, true).then(pull), Alignment.BottomCenter) { CoverPic(b, 900, 16.dp, Modifier.fillMaxSize(), 14.dp); Return() }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { under(); Tools(b, wide) { open = it } }
        } else Column(Modifier.fillMaxSize().padding(pad).then(if (large) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
            Box((if (large) Modifier.height(200.dp) else Modifier.weight(1f)).fillMaxWidth().then(pull).padding(26.dp, 2.dp, 26.dp, 14.dp), Alignment.Center) {
                CoverPic(b, 900, 16.dp, Modifier.widthIn(max = 440.dp).aspectRatio(1f, false), 16.dp)
                Box(Modifier.align(Alignment.BottomCenter)) { Return() }
            }
            Column(Modifier.padding(horizontal = 26.dp), content = under)
            Tools(b, false, Modifier.padding(14.dp, 6.dp, 14.dp, 8.dp)) { open = it }
        }
    }
    if (locked) Locked(b, t) { locked = false }
    when (open) {
        Open.SPEED -> SpeedSheet(b) { open = null }
        Open.TIMER -> TimerSheet({ open = null; go(Screen.TIMER) }) { open = null }
        Open.MARKS -> MarksSheet(b) { open = null }
        Open.CHAPTERS -> ChaptersSheet { open = null }
        Open.PLACE -> PlaceSheet(b) { open = null }
        Open.MORE -> BookSheet(Library.books.firstOrNull { it.id == b.id } ?: b) { open = null }
        null -> {}
    }
}

/** After a far jump, made perhaps by accident, or after falling asleep: the way back. */
@Composable
private fun Return() {
    val jump = Play.before
    val to = jump ?: Play.slept ?: return
    if (jump != null) LaunchedEffect(jump, Play.beforeAt) { delay((30_000 - (SystemClock.elapsedRealtime() - Play.beforeAt)).coerceAtLeast(0)); Play.before = null }
    Button({ if (jump != null) { Play.act { seek(to) }; Play.before = null } else Play.act { seek(to, true) } }, Modifier.padding(12.dp).heightIn(min = 50.dp), elevation = ButtonDefaults.buttonElevation(6.dp), contentPadding = PaddingValues(18.dp, 7.dp, 22.dp, 7.dp)) {
        Ic(R.drawable.ic_undo, null, size = 20.dp); Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, false)) {
            Text(if (jump != null) "Вернуться" else "Уснули? К началу таймера", maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Play.name(to), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        }
    }
}

/** Nothing on the screen answers until the lock is held: for a pocket and for a walk. */
@Composable
private fun Locked(b: Book, t: Tint, unlock: () -> Unit) {
    BackHandler {}
    val h = LocalHapticFeedback.current
    var held by remember { mutableStateOf(false) }
    val ring by animateFloatAsState(if (held) 1f else 0f, tween(if (held) HOLD else 150, easing = LinearEasing))
    LaunchedEffect(held) { if (held) { delay(HOLD.toLong()); h.performHapticFeedback(HapticFeedbackType.LongPress); unlock() } }
    Box(Modifier.fillMaxSize()) {
        // A layer of its own takes the touches: laid over the lock itself it would take the holding too.
        Box(Modifier.fillMaxSize().background(Color(t.at(.16f, .6f))).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), Arrangement.spacedBy(10.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            val dim = Color(t.at(.76f, .3f))
            CompositionLocalProvider(LocalContentColor provides Color(t.at(.93f, .15f))) {
                Text(glued(b.title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (Play.chapters.size > 1) Play.chapterName().let { Text(it, textAlign = TextAlign.Center, maxLines = 2, color = dim) }
                Text(if (Play.playing) "Книга играет" else "Пауза", color = dim)
                Spacer(Modifier.height(36.dp))
                Box(
                    Modifier.size(124.dp).pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); held = true; waitForUpOrCancellation(); held = false } }
                        .semantics { contentDescription = "Открыть экран"; onClick { unlock(); true } }, Alignment.Center,
                ) {
                    Box(Modifier.size(104.dp).background(Color(t.at(.30f, .7f)), CircleShape), Alignment.Center) { Ic(R.drawable.ic_lock, null, size = 44.dp) }
                    CircularProgressIndicator({ ring }, Modifier.fillMaxSize().clearAndSetSemantics {}, color = Color.White, trackColor = Color.Transparent, strokeWidth = 5.dp)
                }
                Text("Удерживайте замок, чтобы открыть", Modifier.padding(top = 6.dp), textAlign = TextAlign.Center)
                Text("Наушники работают как обычно", textAlign = TextAlign.Center, color = dim, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
private const val HOLD = 700

@Composable
private fun Names(b: Book) {
    Text(glued(b.title), style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (b.author.isNotEmpty()) Text(b.author, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(4.dp))
}

/** The bar shows the chapter: over a whole book of ten hours a finger cannot aim. The whole book is in the words under it. */
@Composable
private fun Place(low: Boolean, chapters: () -> Unit, more: () -> Unit) {
    val n = Play.chapterAt(Play.pos)
    val c = Play.chapters.getOrNull(n) ?: return
    var drag by remember { mutableStateOf<Float?>(null) }
    val long = (c.end - c.start).coerceAtLeast(1)
    val now = drag?.let { (it * long).toLong() } ?: (Play.pos - c.start).coerceIn(0, long)
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    if (Play.chapters.size > 1) Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Показать главы", onClick = chapters).heightIn(min = if (low) 34.dp else 42.dp), verticalAlignment = Alignment.CenterVertically) {
        val plain = c.title == "Глава ${n + 1}"
        Text(c.title, Modifier.weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Text(if (plain) " из ${Play.chapters.size}" else "${n + 1} из ${Play.chapters.size}", Modifier.padding(start = if (plain) 0.dp else 10.dp), color = dim, style = if (plain) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
        Ic(R.drawable.ic_right, null, Modifier.padding(start = 4.dp), size = 20.dp, tint = dim)
    }
    Bar(now.toFloat() / long, "Место в главе", if (low) Modifier.height(34.dp) else Modifier, done = { drag?.takeIf { c.end > c.start }?.let { d -> val to = c.start + (d * long).toLong().coerceAtMost(long - 500); Play.act { seek(to, true) } }; drag = null }) { drag = it }
    val at = c.start + now
    val left = ((Play.total - at) / Play.speed).toLong()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val digits = MaterialTheme.typography.bodyMedium.even
        Text(clock(now), style = digits)
        Box(Modifier.weight(1f).padding(horizontal = 6.dp), Alignment.Center) {
            Surface(more, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface) {
                Fit("${if (Play.total > 0) at * 100 / Play.total else 0}% книги, ещё ${words(left)}", Modifier.padding(14.dp, 8.dp).semantics { contentDescription = "Прослушано ${if (Play.total > 0) at * 100 / Play.total else 0}% книги, осталось ${words(left)}. Место в книге и где вы были" }, style = digits)
            }
        }
        Text("−${clock(long - now)}", style = digits)
    }
}

/** The end of the book: what to do next. */
@Composable
private fun Finished(b: Book, places: () -> Unit) = Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), Arrangement.spacedBy(6.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) { Ic(R.drawable.ic_done, null, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Книга прочитана", style = MaterialTheme.typography.titleMedium) }
    nextBook(b, Library.books)?.let { n -> Button({ Play.open(n.id) }) { Ic(R.drawable.ic_play, null, size = 20.dp); Spacer(Modifier.width(6.dp)); Text("Дальше: ${n.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    val wipe = wiper(b)
    OutlinedButton(wipe) { Ic(R.drawable.ic_delete, null, size = 18.dp); Spacer(Modifier.width(6.dp)); Text("Удалить файлы, освободить ${bytes(remember(b.id) { Store.size(b.id) })}") }
    TextButton(places, contentPadding = PaddingValues(0.dp, 8.dp)) { Ic(R.drawable.ic_history, null, size = 18.dp); Spacer(Modifier.width(6.dp)); Text("Вернуться к месту, где вы были") }
}

@Composable
private fun Controls(low: Boolean) = Row(Modifier.fillMaxWidth().padding(top = if (low) 2.dp else 10.dp, bottom = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    // The outer signs stand exactly on the edges of the bar.
    IconButton(felt { Play.act { chapter(-1) } }, Modifier.offset(x = (-16).dp).size(52.dp)) { Ic(R.drawable.ic_prev, "Начало главы, ещё раз: предыдущая глава", size = 34.dp) }
    SkipButton(-Prefs.back, if (low) 58 else 66) { Play.act { skip(-Prefs.back) } }
    val label = if (Play.playing) "Пауза" else if (Play.book?.done == true) "Слушать сначала" else "Слушать"
    Surface(felt { Play.act { toggle() } }, Modifier.size(if (low) 66.dp else 84.dp).semantics { contentDescription = label }, shape = CircleShape, color = MaterialTheme.colorScheme.primary, shadowElevation = 6.dp) {
        Box(contentAlignment = Alignment.Center) { AnimatedContent(Play.playing, transitionSpec = { (scaleIn(tween(160), .7f) + fadeIn(tween(160))) togetherWith fadeOut(tween(90)) }, label = "") { Ic(if (it) R.drawable.ic_pause else R.drawable.ic_play, null, size = if (low) 38.dp else 46.dp) } }
    }
    SkipButton(Prefs.forward, if (low) 58 else 66) { Play.act { skip(Prefs.forward) } }
    IconButton(felt { Play.act { chapter(1) } }, Modifier.offset(x = 16.dp).size(52.dp)) { Ic(R.drawable.ic_next, "Следующая глава", size = 34.dp) }
}

@Composable
private fun Tools(b: Book, low: Boolean, modifier: Modifier = Modifier, open: (Open) -> Unit) = Row(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(26.dp)).padding(5.dp), Arrangement.spacedBy(2.dp)) {
    Tool(low, R.drawable.ic_speed, times(Play.speed), "Скорость и звук", Play.speed != 1f || b.boost > 0 || b.tone != Voice.PLAIN) { open(Open.SPEED) }
    Tool(low, R.drawable.ic_timer, if (Play.timer > 0) clock(Play.timer) else "Таймер", "Таймер сна", Play.timer > 0) { open(Open.TIMER) }
    Tool(low, R.drawable.ic_bookmark, "Закладки", "Закладки", false) { open(Open.MARKS) }
    Tool(low, R.drawable.ic_chapters, "Главы", "Главы", false) { open(Open.CHAPTERS) }
}

/** [on]: it changes the sound or the time now; seen by the filled ground, not by the colour alone. */
@Composable
private fun RowScope.Tool(low: Boolean, icon: Int, text: String, label: String, on: Boolean, onClick: () -> Unit) =
    Surface(onClick, Modifier.weight(1f), shape = RoundedCornerShape(21.dp), color = if (on) MaterialTheme.colorScheme.secondaryContainer.let { if (Prefs.tinted) it else MaterialTheme.colorScheme.surfaceContainerHighest } else Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
        val small = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp).even
        if (low) Row(Modifier.padding(4.dp, 8.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Ic(icon, label, size = 22.dp); Fit(text, style = small) }
        else Column(Modifier.padding(2.dp, 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Ic(icon, label, size = 25.dp)
            Fit(text, Modifier.padding(top = 4.dp), style = small)
        }
    }

@Composable
private fun SpeedSheet(b: Book, close: () -> Unit) = Sheet("Скорость и звук", close) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
        // The common speed is not written down as the book's own: the book then follows the settings.
        val set = { v: Float -> val s = ((v * 20).roundToInt() / 20f).coerceIn(.5f, 3.5f); if (s != Play.speed) Play.setSound(speed = if (s == Prefs.speed) 0f else s) }
        Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
            FilledTonalIconButton(felt { set(Play.speed - .05f) }, Modifier.size(56.dp).semantics { contentDescription = "Медленнее" }) { Text("−", fontSize = 26.sp) }
            Text(times(Play.speed), Modifier.width(150.dp), style = MaterialTheme.typography.displaySmall.even, textAlign = TextAlign.Center)
            FilledTonalIconButton(felt { set(Play.speed + .05f) }, Modifier.size(56.dp).semantics { contentDescription = "Быстрее" }) { Text("+", fontSize = 26.sp) }
        }
        Bar(Play.speed, "Скорость", Modifier.padding(vertical = 4.dp), .5f..3.5f, set = set)
        Chips(listOf(.8f, 1f, 1.1f, 1.25f, 1.5f, 1.75f, 2f), Play.speed, ::times, set = set)
        if (Play.speed != Prefs.speed) TextButton({ Prefs.speed = Play.speed; Play.setSound(speed = 0f) }, contentPadding = PaddingValues(0.dp, 8.dp)) { Text("Сделать обычной и для других книг") }
        else Text("Это обычная скорость, она общая для книг", Modifier.padding(vertical = 14.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Row(Modifier.fillMaxWidth().clickable { Play.setSound(silence = !(b.silence ?: Prefs.silence)) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("Сокращать длинные паузы", "Голос при этом не ускоряется", Modifier.weight(1f)); Switch(b.silence ?: Prefs.silence, { Play.setSound(silence = it) })
        }
        Text("Громче, чем позволяет телефон", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        Chips(listOf(0, 4, 8, 12), b.boost, { when (it) { 0 -> "Нет"; 4 -> "Немного"; 8 -> "Заметно"; else -> "Сильно" } }) { Play.setSound(boost = it) }
        Text("Голос чтеца", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium)
        Chips(Voice.entries, b.tone, { it.title }) { Play.setSound(tone = it) }
        Text("Выбранное здесь запоминается только для этой книги.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TimerSheet(settings: () -> Unit, close: () -> Unit) = Sheet("Таймер сна", close) {
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
        if (Play.timer > 0) {
            Text(clock(Play.timer), Modifier.fillMaxWidth(), style = MaterialTheme.typography.displayMedium.even, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
            Text(if (Play.timerChapter) "до конца: ${Play.chapters.getOrNull(Play.stopChapter)?.title ?: "глава"}" else if (Play.playing) "и книга остановится" else "Пауза: время не идёт", Modifier.fillMaxWidth(), color = dim, textAlign = TextAlign.Center)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                listOf(5, 15).forEach { m -> FilledTonalButton(felt { Play.act { addTime(m * 60_000L) } }, Modifier.weight(1f).height(50.dp), contentPadding = PaddingValues(4.dp)) { Fit("Ещё $m мин") } }
            }
            OutlinedButton({ PlayService.offTimer(); close() }, Modifier.fillMaxWidth().padding(vertical = 8.dp).height(50.dp)) { Text("Выключить таймер") }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
        }
        var min by remember { mutableIntStateOf(Prefs.timer) }
        fun start(m: Int) { Prefs.timer = m; Play.act { startTimer(m * 60_000L) }; close() }
        Text(if (Play.timer > 0) "Поставить заново" else "Остановить книгу через", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
        listOf(10, 15, 20, 30, 45, 60).chunked(3).forEach { line ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                line.forEach { m -> OutlinedButton({ start(m) }, Modifier.weight(1f).height(46.dp), contentPadding = PaddingValues(4.dp)) { Fit("$m мин") } }
            }
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Bar(min.toFloat(), "Своё время, минут", Modifier.weight(1f), 1f..120f) { min = it.roundToInt() }
            Button({ start(min) }, Modifier.padding(start = 22.dp)) { Text("Через $min мин") }
        }
        if (Play.chapters.size > 1) {
            val n = Play.chapterAt(Play.pos)
            Text("Или по главам", Modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                (0..1).forEach { more ->
                    Play.chapters.getOrNull(n + more)?.let { c ->
                        FilledTonalButton({ Play.act { startChapterTimer(more) }; close() }, Modifier.weight(1f).heightIn(min = 58.dp), contentPadding = PaddingValues(6.dp)) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) { Fit(if (more == 0) "Конец этой" else "Конец следующей"); Fit(words(((c.end - Play.pos) / Play.speed).toLong()), style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
        TextButton(settings, Modifier.padding(top = 6.dp)) { Ic(R.drawable.ic_settings, null, size = 18.dp); Spacer(Modifier.width(8.dp)); Text("Затихание, встряхивание, вечер") }
    }
}

private val made = DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm")
private fun whenWas(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()); val today = LocalDate.now(); val hm = "%d:%02d".format(t.hour, t.minute)
    return when (t.toLocalDate()) { today -> "Сегодня $hm"; today.minusDays(1) -> "Вчера $hm"; else -> "%02d.%02d %s".format(t.dayOfMonth, t.monthValue, hm) }
}

/** The whole book under the finger, exact steps, and the places where the listener has been. */
@Composable
private fun PlaceSheet(b: Book, close: () -> Unit) = Sheet("Место в книге", close) {
    // "The book was playing" helps to find the place next morning, later it is only noise.
    val past = remember { val day = System.currentTimeMillis() - 24 * 3_600_000L; Store.past(b.id, Play.tracks).filter { it.why != Why.GOING || it.at > day }.take(60) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val at = drag?.let { (it * Play.total).toLong() } ?: Play.pos
    LazyColumn {
        item {
            Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(clock(at), style = MaterialTheme.typography.displaySmall.even, color = MaterialTheme.colorScheme.primary)
                Text("из ${clock(Play.total)}, ${if (Play.total > 0) at * 100 / Play.total else 0}%", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (Play.chapters.size > 1) Text(Play.chapters.getOrNull(Play.chapterAt(at))?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                Bar(at.toFloat() / Play.total.coerceAtLeast(1), "Место в книге", done = { drag?.takeIf { Play.total > 2000 }?.let { d -> val to = (d * Play.total).toLong().coerceAtMost(Play.total - 2000); Play.act { seek(to, true) } }; drag = null }) { drag = it }
                for (sign in listOf(-1, 1)) Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
                    listOf(1, 5, 30).forEach { m ->
                        FilledTonalButton(felt { Play.act { seek((Play.pos + sign * m * 60_000L).coerceAtMost(maxOf(Play.pos, Play.total - 2000)), true) } }, Modifier.weight(1f).height(48.dp), contentPadding = PaddingValues(2.dp)) { Fit("${if (sign < 0) "−" else "+"}$m мин") }
                    }
                }
            }
            Text("Где вы были", Modifier.padding(24.dp, 18.dp, 24.dp, 4.dp), style = MaterialTheme.typography.titleMedium)
            Text(if (past.isEmpty()) "Здесь появятся места, где вы ставили паузу, перематывали или уснули" else "Нажмите, чтобы вернуться сюда", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(past) { p ->
            Row(Modifier.fillMaxWidth().clickable { Play.act { seek(p.pos, true); resume() }; close() }.padding(24.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(Play.name(p.pos), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    Text("${whenWas(p.at)}. ${p.why.text}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun MarksSheet(b: Book, close: () -> Unit) = Sheet("Закладки", close) {
    var list by remember { mutableStateOf(Store.marks(b.id, Play.tracks)) }
    var edit by remember { mutableStateOf<Mark?>(null) }
    var gone by remember { mutableStateOf<Mark?>(null) }
    val again = { list = Store.marks(b.id, Play.tracks) }
    fun put(at: Long, note: String) { val (i, ms) = Play.at(at); Store.addMark(b.id, Play.tracks[i], ms, note); again() }
    Button(felt { put(Play.pos, "") }, Modifier.padding(horizontal = 24.dp).fillMaxWidth().height(52.dp), enabled = Play.tracks.isNotEmpty()) {
        Ic(R.drawable.ic_bookmark_add, null); Spacer(Modifier.width(8.dp)); Text("Поставить здесь, ${clock(Play.pos - (Play.chapters.getOrNull(Play.chapterAt(Play.pos))?.start ?: 0))}")
    }
    gone?.let { m -> Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) { Text("Закладка удалена", Modifier.weight(1f)); TextButton({ put(m.pos, m.note); gone = null }) { Text("Вернуть") } } }
    if (list.isEmpty() && gone == null) Text("Закладок в этой книге нет", Modifier.padding(24.dp, 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyColumn(Modifier.padding(top = 8.dp)) {
        itemsIndexed(list, { _, m -> m.id }) { _, m ->
            Row(Modifier.fillMaxWidth().clickable { Play.act { seek(m.pos, true); resume() }; close() }.padding(start = 24.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.note.ifEmpty { Play.name(m.pos) }, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text((if (m.note.isEmpty()) "" else Play.name(m.pos) + ". ") + "Поставлена ${made.format(Instant.ofEpochMilli(m.made).atZone(ZoneId.systemDefault()))}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton({ edit = m }) { Ic(R.drawable.ic_edit, "Подписать", size = 22.dp) }
                IconButton({ Store.dropMark(m.id); gone = m; again() }) { Ic(R.drawable.ic_delete, "Удалить закладку", size = 22.dp) }
            }
        }
    }
    edit?.let { m ->
        var t by remember(m) { mutableStateOf(m.note) }
        Ask({ edit = null }, title = { Text("Подпись к закладке") }, text = { OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth()) },
            confirmButton = { Button({ Store.noteMark(m.id, t.trim()); again(); edit = null }) { Text("Сохранить") } }, dismissButton = { TextButton({ edit = null }) { Text("Отмена") } })
    }
}

@Composable
private fun ChaptersSheet(close: () -> Unit) = Sheet("Главы", close) {
    val now = Play.chapterAt(Play.pos)
    LazyColumn(state = rememberLazyListState((now - 3).coerceAtLeast(0))) {
        itemsIndexed(Play.chapters) { i, c ->
            val on = i == now
            Row(Modifier.fillMaxWidth().background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).clickable { Play.act { seek(c.start, true); resume() }; close() }.padding(24.dp, 13.dp), verticalAlignment = Alignment.CenterVertically) {
                val color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else if (i < now) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                Box(Modifier.width(30.dp)) { if (on) Ic(if (Play.playing) R.drawable.ic_play else R.drawable.ic_pause, "Сейчас", size = 20.dp, tint = color) else if (i < now) Ic(R.drawable.ic_done, "Прослушана", size = 20.dp, tint = MaterialTheme.colorScheme.primary) }
                Text(c.title, Modifier.weight(1f), color = color, style = MaterialTheme.typography.bodyLarge, fontWeight = if (on) FontWeight.SemiBold else null)
                Text(clock(c.end - c.start), Modifier.padding(start = 12.dp), color = color, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
