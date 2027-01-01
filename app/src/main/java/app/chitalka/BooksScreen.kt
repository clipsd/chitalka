// BooksScreen.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.app.Activity
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Shelf(val title: String, val fits: (Book) -> Boolean) {
    ALL("Все", { true }), STARTED("Начатые", { it.started }), NEW("Новые", { !it.done && it.pos == 0L }), DONE("Прочитанные", { it.done })
}

@Composable
fun BooksScreen(incoming: List<Uri>, setIncoming: (List<Uri>) -> Unit, go: (Screen) -> Unit) {
    val c = LocalContext.current
    var allowed by remember { mutableStateOf(Library.allowed()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = Library.allowed(); if (it) { Library.scan(); Library.scan(true) } else Library.message = "Без этого разрешения книги не видны" }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) setIncoming(it) }
    val add = { pick.launch(arrayOf("audio/*", "application/zip", "application/x-zip-compressed", "application/octet-stream")) }
    var shelf by rememberSaveable { mutableStateOf(Shelf.ALL) }
    var find by rememberSaveable { mutableStateOf<String?>(null) }
    var sorting by rememberSaveable { mutableStateOf(false) }
    var moreId by rememberSaveable { mutableIntStateOf(0) }
    // The permission may have been given in the settings of the phone; the book that plays has moved on since the last pause.
    // The questions of the first start go one after another: each opens a window of the phone, and the return from it is a new "resume".
    var offer by rememberSaveable { mutableStateOf(false) }
    var granting by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        allowed = Library.allowed(); Library.reload()
        if (granting) { granting = false; Library.message = if (Update.mayInstall(c)) "Готово: новые версии будут ставиться сами" else "Включить можно позже: Настройки, «Обновления»" }
        if (allowed) {
            // A refusal is respected, the question stays in the settings.
            val power = !Prefs.askedPower && !Power.free(c); Prefs.askedPower = true
            if (power) Power.ask(c) else if (!Prefs.askedUpdate && Prefs.autoUpdate && !Update.mayInstall(c)) offer = true
        }
        onPauseOrDispose {}
    }
    val snack = remember { SnackbarHostState() }
    Messages(snack)
    BackHandler(find != null) { find = null }

    val all = Library.books.filter { !it.hidden }
    val order: Comparator<Book> = when (Prefs.order) {
        Order.PLAYED -> compareByDescending<Book> { maxOf(it.played, it.added) }
        Order.ADDED -> compareByDescending { it.added }
        Order.TITLE -> Comparator { a, b -> natural.compare(a.title, b.title) }
        Order.AUTHOR -> Comparator<Book> { a, b -> natural.compare(a.author, b.author) }.then { a, b -> natural.compare(a.title, b.title) }
        Order.LENGTH -> compareByDescending { it.total }
    }
    val q = find?.trim().orEmpty()
    val list = all.filter { (q.isNotEmpty() || shelf.fits(it)) && (q.isEmpty() || it.title.contains(q, true) || it.author.contains(q, true)) }.sortedWith(order)

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                {
                    if (find == null) Text("Книги", style = MaterialTheme.typography.headlineMedium) else {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                        TextField(find!!, { find = it }, Modifier.fillMaxWidth().focusRequester(focus), textStyle = MaterialTheme.typography.bodyLarge, placeholder = { Text("Название или автор", style = MaterialTheme.typography.bodyLarge) },
                            leadingIcon = { Ic(R.drawable.ic_search, null, size = 22.dp) }, singleLine = true, shape = CircleShape,
                            colors = MaterialTheme.colorScheme.surfaceContainerHighest.let { x -> TextFieldDefaults.colors(focusedContainerColor = x, unfocusedContainerColor = x, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent) })
                    }
                },
                actions = {
                    if (find != null) IconButton({ find = null }) { Ic(R.drawable.ic_close, "Закрыть поиск") }
                    else {
                        if (all.isNotEmpty()) {
                            IconButton({ find = "" }) { Ic(R.drawable.ic_search, "Найти") }
                            IconButton(add) { Ic(R.drawable.ic_add, "Добавить книгу") }
                        }
                        IconButton({ go(Screen.SETTINGS) }) { Ic(R.drawable.ic_settings, "Настройки") }
                    }
                },
            )
        },
    ) { pad ->
        val side = LocalLayoutDirection.current
        Column(Modifier.fillMaxSize().padding(pad.calculateStartPadding(side), pad.calculateTopPadding(), pad.calculateEndPadding(side))) {
            Library.adding?.let {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Копирую «$it». Не закрывайте приложение.", Modifier.padding(18.dp, 10.dp))
            }
            if (allowed && find == null && Update.found != null) Box(Modifier.padding(18.dp, 4.dp, 18.dp, 10.dp)) { UpdateCard() }
            if (!allowed) Empty("Нужен доступ к аудиофайлам", "Телефон спросит разрешение один раз. Приложение увидит только звуковые файлы, без фотографий и документов.") {
                Button({ if (!shouldAsk(c)) ask.launch(Library.permission) else openPermissions(c) }) { Text("Разрешить") }
            }
            else if (all.isEmpty()) Empty("Книг пока нет", "Скопируйте папку с книгой с компьютера в папку ${Prefs.roots.firstOrNull()?.trimEnd('/') ?: "Audiobooks"}. Или добавьте файлы и архив zip прямо здесь: из загрузок, Telegram, Диска.") {
                Button(add) { Ic(R.drawable.ic_add, null, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Добавить файлы") }
                OutlinedButton({ go(Screen.FOLDERS) }) { Ic(R.drawable.ic_folder, null, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Выбрать папку на телефоне") }
                TextButton({ Library.scan(true) }) { Text(if (Library.busy) "Ищу…" else "Искать снова") }
            }
            else {
                // Only the shelves with books; one kind of books needs no shelves at all.
                val shelves = Shelf.entries.filter { x -> x == Shelf.ALL || all.any(x.fits) }
                LaunchedEffect(shelves) { if (shelf !in shelves) shelf = Shelf.ALL }
                val play = { b: Book -> Play.open(b.id) { go(Screen.PLAYER) } }
                // The book to go on with lies on top of the shelf and is not repeated on it.
                val top = if (find != null) null else Play.book?.let { b -> if (b.done) nextBook(b, Library.books) ?: all.filter { it.started }.maxByOrNull { it.played } ?: b else b }?.let { b -> all.firstOrNull { it.id == b.id } }
                val rest = list.filter { it.id != top?.id }
                val state = rememberLazyGridState()
                // Another book has come to the top: show it, wherever the shelf was.
                var shown by rememberSaveable { mutableIntStateOf(0) }
                LaunchedEffect(top?.id) { if (top != null && top.id != shown) { shown = top.id; state.scrollToItem(0) } }
                val passed by remember { derivedStateOf { state.firstVisibleItemIndex > 0 } }
                val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                Box(Modifier.weight(1f)) {
                    LazyVerticalGrid(
                        if (Prefs.grid) GridCells.Adaptive(140.dp) else GridCells.Fixed(1), Modifier.fillMaxSize(), state,
                        PaddingValues(18.dp, 6.dp, 18.dp, pad.calculateBottomPadding() + 96.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(if (Prefs.grid) 20.dp else 4.dp),
                    ) {
                        if (top != null) item("top", full) { Hero(top, { moreId = top.id }) { if (Play.book?.id == top.id) go(Screen.PLAYER) else play(top) } }
                        if (find == null && all.size > 1) item("shelves", full) { Shelves(shelves, shelf, { shelf = it }) { sorting = true } }
                        if (rest.isEmpty() && (q.isNotEmpty() || all.size > 1)) item("none", full) { Text(if (q.isEmpty()) "Здесь ничего нет" else "Не нашлось: «$q»", Modifier.padding(32.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        items(rest, { it.id }) { b -> Box(Modifier.animateItem()) { if (Prefs.grid) Tile(b, { moreId = b.id }) { play(b) } else Line(b, { moreId = b.id }) { play(b) } } }
                    }
                    androidx.compose.animation.AnimatedVisibility(top == null || passed, Modifier.align(Alignment.BottomCenter), slideInVertically { it } + fadeIn(), slideOutVertically { it } + fadeOut()) { Mini { go(Screen.PLAYER) } }
                }
            }
        }
    }
    if (sorting) Sheet("Порядок и вид", { sorting = false }) { Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
            listOf(false to "Список", true to "Обложки").forEach { (grid, t) ->
                val on = Prefs.grid == grid; val go2 = { Prefs.grid = grid; sorting = false }
                if (on) Button(go2, Modifier.weight(1f).height(50.dp)) { Ic(if (grid) R.drawable.ic_grid else R.drawable.ic_list, null, size = 20.dp); Spacer(Modifier.width(8.dp)); Text(t) }
                else OutlinedButton(go2, Modifier.weight(1f).height(50.dp)) { Ic(if (grid) R.drawable.ic_grid else R.drawable.ic_list, null, size = 20.dp); Spacer(Modifier.width(8.dp)); Text(t) }
            }
        }
        Order.entries.forEach { o ->
            Row(Modifier.fillMaxWidth().clickable { Prefs.order = o; sorting = false }.padding(20.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(Prefs.order == o, null, Modifier.padding(8.dp)); Text(o.title, style = MaterialTheme.typography.bodyLarge) }
        }
    } }
    Library.books.firstOrNull { it.id == moreId }?.let { BookSheet(it) { moreId = 0 } }
    if (offer && incoming.isEmpty()) {
        val answer = { offer = false; Prefs.askedUpdate = true }
        Ask(answer, title = { Text("Обновлять Читалку автоматически?") },
            text = { Text("Новые версии будут ставиться сами, обычно ночью по Wi-Fi. Книги и закладки останутся.\n\nСейчас откроется страница телефона: включите на ней переключатель и вернитесь назад.") },
            confirmButton = { Button({ answer(); granting = true; Update.askRight(c) }) { Text("Включить") } },
            dismissButton = { TextButton(answer) { Text("Не сейчас") } })
    }
    if (incoming.isNotEmpty()) {
        var name by rememberSaveable(incoming) { mutableStateOf(commonName(incoming.map(Library::nameOf))) }
        Ask({ setIncoming(emptyList()) }, title = { Text("Добавить книгу") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (incoming.size == 1) "Файл скопируется в папку Audiobooks. Исходный останется на месте." else "${plural(incoming.size, "файл", "файла", "файлов")}: копии лягут в папку Audiobooks, исходные останутся на месте.")
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Название") }, supportingText = { Text("Можно «Автор - Название»") })
                }
            },
            confirmButton = { Button({ Library.add(incoming, name); setIncoming(emptyList()) }, enabled = folderName(name).isNotEmpty()) { Text("Добавить") } },
            dismissButton = { TextButton({ setIncoming(emptyList()) }) { Text("Отмена") } })
    }
}

private var askedBefore = false
private fun shouldAsk(c: android.content.Context): Boolean {
    // Refused twice: Android does not show its question any more, only its settings help.
    val a = c as? Activity ?: return false
    val shut = askedBefore && !a.shouldShowRequestPermissionRationale(Library.permission)
    askedBefore = true
    return shut
}
private fun openPermissions(c: android.content.Context) = c.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))

@Composable
private fun Empty(title: String, text: String, buttons: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Box(Modifier.padding(bottom = 22.dp).size(290.dp, 180.dp), Alignment.Center) {
            val cards = Prefs.cards
            // Every day other countries.
            val first = remember { (LocalDate.now().toEpochDay() * 3).mod(PLACES.size) }
            val pics by produceState(emptyList(), cards) { value = withContext(Dispatchers.IO) { List(3) { i -> (if (cards == Cards.NONE) Cover.blank(listOf(3, 1, 0)[i], 420) else Cover.view(PLACES[(first + i) % PLACES.size], 420)).asImageBitmap() } } }
            pics.forEachIndexed { i, p -> Image(p, null, Modifier.offset((-72 + i * 72).dp, if (i == 1) 0.dp else 8.dp).rotate(-9f + 9 * i).size(140.dp).shadow(8.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))) }
        }
        Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp)); buttons()
    }

/** The book that is being listened to: one large button goes on with it. */
@Composable
private fun Hero(b: Book, more: () -> Unit, open: () -> Unit) {
    val t = rememberTint(b)
    val back by animateColorAsState(Color(t.at(.41f)), tween(350))
    val live = Play.book?.id == b.id
    val (pos, _) = stateOf(b); val on = live && Play.playing
    BookTheme(t) {
        Column(Modifier.fillMaxWidth().shadow(6.dp, RoundedCornerShape(26.dp), spotColor = Color.Black.copy(alpha = .5f)).clip(RoundedCornerShape(26.dp)).background(back).combinedClickable(onLongClick = more, onClick = open).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoverPic(b, 400, 10.dp, Modifier.size(112.dp), 5.dp)
                Column(Modifier.weight(1f).padding(start = 15.dp, end = 4.dp)) {
                    Text(glued(b.title), style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (b.author.isNotEmpty()) Text(b.author, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (live && !b.done && Play.chapters.size > 1) Text(Play.chapterName(), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val part = if (b.done || b.total <= 0) 0f else pos.toFloat() / b.total
            Surface(felt { if (live) Play.act { toggle() } else Play.open(b.id) }, Modifier.fillMaxWidth().padding(top = 14.dp), shape = CircleShape, color = Color(t.at(.47f)), contentColor = Color.White) {
                val done = Color(t.at(.55f))
                Row(Modifier.drawBehind { drawRect(done, size = Size(size.width * part, size.height)) }.heightIn(min = 54.dp).padding(16.dp, 6.dp, 18.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(if (on) R.drawable.ic_pause else R.drawable.ic_play, null, size = 28.dp)
                    Text(if (on) "Пауза" else if (b.done) "Сначала" else "Слушать", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Fit(if (b.done) "прочитана" else if (pos > 0) "осталось ${words(left(b, pos))}" else words(b.total), Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.End))
                }
            }
        }
    }
}

@Composable
private fun Shelves(all: List<Shelf>, now: Shelf, set: (Shelf) -> Unit, sort: () -> Unit) = Row(Modifier.fillMaxWidth().padding(top = if (Prefs.grid) 0.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp)) {
        if (all.size > 2) all.forEach { x ->
            Surface(selected = x == now, onClick = { set(x) }, shape = CircleShape, color = if (x == now) MaterialTheme.colorScheme.primary else Color.Transparent, contentColor = if (x == now) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant) {
                Text(x.title, Modifier.padding(15.dp, 10.dp), style = MaterialTheme.typography.labelLarge)
            }
        } else Text("На полке", style = MaterialTheme.typography.titleLarge)
    }
    IconButton(sort, Modifier.offset(x = 10.dp)) { Ic(R.drawable.ic_sort, "Порядок и вид книг", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

private fun stateOf(b: Book): Pair<Long, String> {
    val pos = if (Play.book?.id == b.id && !b.done) Play.pos else b.pos
    return pos to when { b.done -> "Прочитана"; pos > 0 -> "Ещё ${words(left(b, pos))}"; else -> words(b.total) }
}
@Composable
private fun State(b: Book) {
    val (pos, text) = stateOf(b); val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (b.done) { Ic(R.drawable.ic_done, null, size = 16.dp, tint = dim); Spacer(Modifier.width(4.dp)) }
        Text(text, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (pos > 0 && !b.done && b.total > 0) Heard(pos.toFloat() / b.total, Color(rememberTint(b).at(if (isDark()) .70f else .56f, 1.3f)), Modifier.padding(top = 7.dp))
}

@Composable
private fun Tile(b: Book, more: () -> Unit, open: () -> Unit) = Column(Modifier.combinedClickable(null, null, onLongClick = more, onClick = open)) {
    CoverPic(b, 480, 10.dp, Modifier.fillMaxWidth().aspectRatio(1f), 5.dp)
    Text(glued(b.title), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Row {
        Column(Modifier.weight(1f)) { State(b) }
        IconButton(more, Modifier.offset(x = 11.dp, y = (-7).dp).size(40.dp)) { Ic(R.drawable.ic_more, "Действия с книгой", size = 20.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun Line(b: Book, more: () -> Unit, open: () -> Unit) = Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).combinedClickable(onLongClick = more, onClick = open).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    CoverPic(b, 240, 9.dp, Modifier.size(76.dp), 3.dp)
    Column(Modifier.weight(1f).padding(start = 15.dp)) {
        Text(glued(b.title), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (b.author.isNotEmpty()) Text(b.author, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        State(b)
    }
    IconButton(more, Modifier.offset(x = 10.dp)) { Ic(R.drawable.ic_more, "Действия с книгой", size = 22.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** The open book, when its large card is not in sight: a strip over the shelf. */
@Composable
private fun Mini(open: () -> Unit) {
    val b = Play.book ?: return
    if (Library.books.none { it.id == b.id }) return
    val t = rememberTint(b)
    val up = Modifier.pointerInput(Unit) { var far = 0f; detectVerticalDragGestures(onDragStart = { far = 0f }, onDragEnd = { if (far < -30.dp.toPx()) open() }) { c, d -> c.consume(); far += d } }
    BookTheme(t) {
        Surface(open, up.navigationBarsPadding().padding(10.dp, 8.dp), shape = RoundedCornerShape(22.dp), color = Color(t.at(.41f)), contentColor = Color.White, shadowElevation = 8.dp) {
            Column {
                Row(Modifier.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    CoverPic(b, 240, 8.dp, Modifier.size(50.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(b.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(if (b.done) "Прочитана" else if (Play.chapters.size > 1) Play.chapterName() else "Осталось ${words(left(b, Play.pos, Play.total))}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SkipButton(-Prefs.back, 48) { Play.act { skip(-Prefs.back) } }
                    Spacer(Modifier.width(4.dp))
                    FilledIconButton(felt { Play.act { toggle() } }, Modifier.size(50.dp)) { Ic(if (Play.playing) R.drawable.ic_pause else R.drawable.ic_play, if (Play.playing) "Пауза" else if (b.done) "Слушать сначала" else "Слушать", size = 28.dp) }
                }
            }
        }
    }
}

@Composable
fun BookSheet(b: Book, close: () -> Unit) {
    // the list lags behind the playing book: its place lives in the player
    val open = Play.book?.id == b.id; val pos = if (open) Play.pos else b.pos
    var edit by remember { mutableStateOf(false) }
    var restart by remember { mutableStateOf(false) }
    var finish by remember { mutableStateOf(false) }
    var place by remember { mutableStateOf(false) }
    val pic = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) { Library.scope.launch { if (withContext(Dispatchers.IO) { Cover.set(App.ctx, b, u) }) Cover.renew() else Library.message = "Картинка не открылась" }; close() } }
    val wipe = wiper(b, close)
    val size = remember(b.id) { bytes(Store.size(b.id)) }
    val dir = remember(b.id) { Store.tracks(b.id).firstOrNull()?.path?.substringBeforeLast('/', "").orEmpty().replace("/", " / ") }
    fun changed() { if (Play.book?.id == b.id) Play.book = Store.book(b.id); Library.reload() }
    fun setDone(done: Boolean) {
        if (Play.book?.id == b.id) { PlayService.live?.pause(); PlayService.live?.forget() }
        Store.setDone(b.id, done); Store.book(b.id)?.let { if (Play.book?.id == b.id) Play.load(it) }; Library.reload(); PlayerWidget.refresh(); close()
    }
    if (edit) {
        var title by remember { mutableStateOf(b.title) }; var author by remember { mutableStateOf(b.author) }
        Ask(close, title = { Text("Название и автор") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { OutlinedTextField(title, { title = it }, label = { Text("Название") }); OutlinedTextField(author, { author = it }, label = { Text("Автор") }) } },
            confirmButton = { Button({ Store.rename(b.id, title.trim(), author.trim()); changed(); close() }, enabled = title.isNotBlank()) { Text("Сохранить") } }, dismissButton = { TextButton(close) { Text("Отмена") } })
        return
    }
    if (restart) {
        Ask(close, title = { Text("Начать сначала?") }, text = { Text("Место ${clock(pos)} забудется. Закладки останутся.") },
            confirmButton = { Button({ setDone(false) }) { Text("Начать сначала") } }, dismissButton = { TextButton(close) { Text("Отмена") } })
        return
    }
    if (finish) {
        Ask(close, title = { Text("Отметить прочитанной?") }, text = { Text("Место ${clock(pos)} забудется. Закладки останутся.") },
            confirmButton = { Button({ setDone(true) }) { Text("Прочитана") } }, dismissButton = { TextButton(close) { Text("Отмена") } })
        return
    }
    if (place) { CountrySheet(b, close); return }
    Sheet(b.title, close) { Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
        Text("${plural(b.count, "файл", "файла", "файлов")}, ${words(b.total)}, $size\nПапка $dir", Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SheetRow(R.drawable.ic_edit, "Название и автор") { edit = true }
        SheetRow(R.drawable.ic_palette, "Карточка страны", remember(b.id) { Cover.place(b) }?.let { "Сейчас ${it.name}, можно сменить" } ?: "Вид страны на обложке") { place = true }
        SheetRow(R.drawable.ic_image, "Своя обложка", "Выбрать картинку из галереи") { pic.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        if (Cover.isOwn(b)) SheetRow(R.drawable.ic_undo, "Вернуть прежнюю обложку") { Cover.reset(b); close() }
        if (b.done || pos > 0) SheetRow(R.drawable.ic_restart, "Начать сначала") { if (b.done) setDone(false) else restart = true }
        if (!b.done) SheetRow(R.drawable.ic_done, "Отметить прочитанной") { if (pos > 0) finish = true else setDone(true) }
        SheetRow(R.drawable.ic_hide, "Убрать из списка", "Файлы останутся, вернуть можно в настройках") { Store.hide(b.id, true); Play.close(b.id); Library.reload(); Library.message = "Книга убрана. Вернуть её можно в настройках"; close() }
        SheetRow(R.drawable.ic_delete, "Удалить файлы книги", "Освободит $size, телефон переспросит", wipe)
    } }
}

/** Deletes the files of the book; the phone itself asks for a permission. */
@Composable
fun wiper(b: Book, then: () -> Unit = {}): () -> Unit {
    val c = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) { Play.close(b.id); Library.scan() }; then() }
    return {
        if (Play.book?.id == b.id) PlayService.live?.pause()
        val files = Store.tracks(b.id).map { Uri.parse(it.uri) }
        if (files.isNotEmpty()) ask.launch(IntentSenderRequest.Builder(MediaStore.createDeleteRequest(c.contentResolver, files).intentSender).build())
    }
}
