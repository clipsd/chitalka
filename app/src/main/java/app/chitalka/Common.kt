// Common.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.filterNotNull

@Composable
fun Ic(@DrawableRes id: Int, label: String?, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = LocalContentColor.current) =
    Icon(painterResource(id), label, modifier.size(size), tint)

/** [side]: how many pixels are enough. [lift]: how high the book lies above the page. */
@Composable
fun CoverPic(b: Book, side: Int, corner: Dp, modifier: Modifier, lift: Dp = 0.dp) {
    val v = Cover.version.intValue
    val pic by produceState<ImageBitmap?>(null, b.id, b.title, b.author, b.total, v) { value = Cover.of(b, side).asImageBitmap() }
    val shape = RoundedCornerShape(corner)
    Box(modifier.shadow(lift, shape, ambientColor = Color.Black.copy(alpha = .5f), spotColor = Color.Black.copy(alpha = .7f)).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        pic?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** How much of the book has been heard. */
@Composable
fun Heard(part: Float, color: Color, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) { Box(Modifier.fillMaxHeight().fillMaxWidth(part.coerceIn(.02f, 1f)).background(color, CircleShape)) }

/** One line that grows smaller instead of being cut: for buttons, when the letters of the phone are large. */
@Composable
fun Fit(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current) =
    Text(text, modifier, color = color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(minOf(9f, style.fontSize.value).sp, style.fontSize, .5.sp))

/** A light tick under the finger: the press has been felt without looking. */
@Composable
fun felt(does: () -> Unit): () -> Unit {
    val h = LocalHapticFeedback.current
    return { h.performHapticFeedback(HapticFeedbackType.ContextClick); does() }
}

/** A plain bar, without the dots of steps and of the end. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Bar(now: Float, label: String, modifier: Modifier = Modifier, range: ClosedFloatingPointRange<Float> = 0f..1f, done: () -> Unit = {}, set: (Float) -> Unit) {
    val s = rememberSliderState(now, trackRange = range)
    SideEffect { if (s.value != now) s.value = now }
    // Wider by the half of the knob on both sides: the line itself begins and ends with the letters around it.
    val out = Modifier.layout { m, c -> val x = 10.dp.roundToPx(); val w = c.maxWidth + 2 * x; val p = m.measure(c.copy(minWidth = w, maxWidth = w)); layout(c.maxWidth, p.height) { p.place(-x, 0) } }
    Slider(s, { s.value = it; set(it) }, modifier.then(out).semantics { contentDescription = label }, onValueChangeFinished = done,
        thumb = { Box(Modifier.size(20.dp).shadow(2.dp, CircleShape).background(MaterialTheme.colorScheme.primary, CircleShape)) },
        track = { SliderDefaults.Track(it, Modifier.height(8.dp), colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest), drawStopIndicator = null, thumbTrackGapSize = 0.dp, trackInsideCornerSize = 0.dp) })
}

/** Shows what [Library.message] says, one after another. */
@Composable
fun Messages(bar: SnackbarHostState) = LaunchedEffect(bar) { snapshotFlow { Library.message }.filterNotNull().collect { Library.message = null; bar.showSnackbar(it, duration = SnackbarDuration.Short) } }

/** A window of its own takes the size of letters from the phone again: here it is given the size chosen in the app. */
@Composable
private fun sized(content: @Composable () -> Unit): @Composable () -> Unit {
    val d = LocalDensity.current
    return { CompositionLocalProvider(LocalDensity provides d, content = content) }
}

/** A question in the middle of the screen. */
@Composable
fun Ask(close: () -> Unit, title: @Composable () -> Unit, text: @Composable () -> Unit, confirmButton: @Composable () -> Unit, dismissButton: @Composable () -> Unit) =
    AlertDialog(close, sized(confirmButton), dismissButton = sized(dismissButton), title = sized(title), text = sized(text))

/** A sheet from the bottom, with a title: everything is under the thumb. */
@Composable
fun Sheet(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val size = LocalDensity.current
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        CompositionLocalProvider(LocalDensity provides size) {
            Text(glued(title), Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            content()
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun SheetRow(icon: Int, text: String, note: String? = null, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(24.dp, 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Ic(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(18.dp))
        Column {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

/** A heading and the settings that belong together: one rounded card cut into cells. */
@Composable
fun Block(title: String, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 6.dp, top = 24.dp, bottom = 10.dp), style = MaterialTheme.typography.titleLarge)
    Column(Modifier.clip(MaterialTheme.shapes.large), Arrangement.spacedBy(2.dp), content = content)
    if (note != null) Text(note, Modifier.padding(start = 6.dp, top = 8.dp, end = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Cell(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    if (onClick == null) Surface(Modifier.fillMaxWidth(), color = color, content = content) else Surface(onClick, Modifier.fillMaxWidth(), color = color, content = content)
}

@Composable
fun Label(title: String, note: String?, modifier: Modifier = Modifier) = Column(modifier) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    if (note != null) Text(note, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** [color]: every line has its own, it is found by the colour before the words are read. */
@Composable
fun Item(title: String, note: String?, icon: Int, color: Long, onClick: () -> Unit) = Cell(onClick) {
    Row(Modifier.fillMaxWidth().padding(16.dp, 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).background(Color(color), CircleShape), Alignment.Center) { Ic(icon, null, size = 22.dp, tint = Color.White) }
        Spacer(Modifier.width(14.dp)); Label(title, note, Modifier.weight(1f))
    }
}

@Composable
fun Toggle(title: String, note: String, on: Boolean, set: (Boolean) -> Unit) = Cell({ set(!on) }) {
    Row(Modifier.fillMaxWidth().padding(18.dp, 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(title, note, Modifier.weight(1f).padding(end = 12.dp)); Switch(on, set)
    }
}

/** Buttons with ready answers, the chosen one is filled. */
@Composable
fun <T> Chips(all: List<T>, now: T?, name: (T) -> String, modifier: Modifier = Modifier, set: (T) -> Unit) =
    FlowRow(modifier.padding(vertical = 6.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(8.dp)) {
        all.forEach { x ->
            val on = x == now; val scheme = MaterialTheme.colorScheme
            Surface(selected = on, onClick = { set(x) }, shape = CircleShape, color = if (on) scheme.primary else Color.Transparent, contentColor = if (on) scheme.onPrimary else scheme.onSurface, border = if (on) null else BorderStroke(1.dp, scheme.outlineVariant)) {
                Box(Modifier.heightIn(min = 42.dp).padding(horizontal = 13.dp), Alignment.Center) { Text(name(x), style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }

/** All the answers are in sight; with [note] each answer is explained. */
@Composable
fun <T> Choice(title: String, all: List<T>, now: T, name: (T) -> String, note: ((T) -> String)? = null, set: (T) -> Unit) = Cell {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)) {
        Text(title, Modifier.padding(horizontal = 18.dp), style = MaterialTheme.typography.titleMedium)
        if (note == null) Chips(all, now, name, Modifier.padding(horizontal = 18.dp), set)
        else all.forEach { x ->
            Row(Modifier.fillMaxWidth().clickable { set(x) }.padding(10.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(x == now, null, Modifier.padding(8.dp))
                Column { Text(name(x), style = MaterialTheme.typography.bodyLarge); Text(note(x), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
fun Page(title: String, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.activity.compose.BackHandler(onBack = back)
    Scaffold(topBar = { TopAppBar({ Text(title) }, navigationIcon = { IconButton(back) { Ic(R.drawable.ic_arrow_back, "Назад") } }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScrolled().padding(16.dp, 0.dp, 16.dp, 28.dp), content = content)
    }
}

@Composable
private fun Modifier.verticalScrolled() = this.then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()))
