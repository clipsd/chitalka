// SettingsScreen.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.provider.DocumentsContract
import android.view.KeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val NOT_BOOKS = listOf("whatsapp", "recordings/", "notifications", "ringtones", "alarms", "viber", "call/")
private val STEPS = listOf(5, 10, 15, 20, 30, 45, 60)

/** A short list: every line says what is set now, the choices are one step deeper. */
@Composable
fun SettingsScreen(back: () -> Unit, go: (Screen) -> Unit) = Page("Настройки", back) {
    val c = LocalContext.current
    var free by remember { mutableStateOf(Power.free(c)) }
    var mayUpdate by remember { mutableStateOf(Update.mayInstall(c)) }
    LifecycleResumeEffect(Unit) { free = Power.free(c); mayUpdate = Update.mayInstall(c); onPauseOrDispose {} }
    Block("Книги") {
        Item("Папки с книгами", Prefs.roots.joinToString { it.trimEnd('/') }.ifEmpty { "Не выбраны" }, R.drawable.ic_folder, 0xFFC0842B) { go(Screen.FOLDERS) }
        val hidden = Library.books.count { it.hidden }
        if (hidden > 0) Item("Убранные из списка", plural(hidden, "книга", "книги", "книг"), R.drawable.ic_hide, 0xFF7B7870) { go(Screen.HIDDEN) }
        Item("Сколько слушаю", remember { Store.days()[LocalDate.now()] ?: 0 }.let { if (it < 60) "Время по дням" else "Сегодня ${words(it * 1000L)}" }, R.drawable.ic_stats, 0xFF3F7D58) { go(Screen.STATS) }
    }
    Block("Прослушивание") {
        Item("Наушники", "Двойное касание: пауза. Что делают другие жесты", R.drawable.ic_headphones, 0xFF3F66B8) { go(Screen.HEADPHONES) }
        Item("Перемотка", "Назад ${Prefs.back} с, вперёд ${Prefs.forward} с", R.drawable.ic_back, 0xFF2E7D8C) { go(Screen.SKIPS) }
        Item("Скорость", "Обычная ${times(Prefs.speed)}" + if (Prefs.silence) ", паузы сокращаются" else "", R.drawable.ic_speed, 0xFFB5533C) { go(Screen.SOUND) }
        Item("Таймер сна", listOfNotNull("затихание".takeIf { Prefs.fade }, "встряхивание".takeIf { Prefs.shake }, "вечером включается сам".takeIf { Prefs.night }).joinToString().replaceFirstChar { it.uppercase() }.ifEmpty { "Без затихания и встряхивания" }, R.drawable.ic_timer, 0xFF6B5AA8) { go(Screen.TIMER) }
        Item("Энергосбережение", if (free) "Отключено для читалки: книга не замолчит с погашенным экраном" else "Телефон может остановить книгу с погашенным экраном. Нажмите, чтобы отключить", R.drawable.ic_battery, if (free) 0xFF3F7D58 else 0xFFB8382C) { if (free) Power.settings(c) else Power.ask(c) }
    }
    Block("Вид") {
        Item("Оформление", "Тема: ${Prefs.theme.title.lowercase()}, текст ${Prefs.fontScale}%", R.drawable.ic_palette, 0xFFA8456B) { go(Screen.LOOK) }
        Item("Карточки стран", Prefs.cards.let { if (it == Cards.NONE) "Выключены" else it.title }, R.drawable.ic_image, 0xFF2E7D8C) { go(Screen.PLACES) }
        val m = AppWidgetManager.getInstance(c)
        if (m.isRequestPinAppWidgetSupported) Item("Виджет на главный экран", "Обложка, пауза и перемотка", R.drawable.ic_widgets, 0xFF4F7F3A) { m.requestPinAppWidget(ComponentName(c, PlayerWidget::class.java), null, null) }
    }
    Block("Приложение") {
        Item("Обновления", Update.found?.let { "Вышла версия $it" } ?: if (!Prefs.autoUpdate) "Только вручную" else if (mayUpdate) "Ставятся сами" else "Нужно разрешение телефона", R.drawable.ic_refresh, 0xFF3F66B8) { go(Screen.UPDATES) }
        Item("О приложении", "Версия ${BuildConfig.VERSION_NAME}, автор, лицензия", R.drawable.ic_info, 0xFF5F6B7A) { go(Screen.ABOUT) }
    }
}

@Composable
fun SkipsScreen(back: () -> Unit) = Page("Перемотка", back) {
    Block("Кнопки на экране, в шторке и в виджете") {
        Choice("Назад, секунд", STEPS, Prefs.back, { "$it" }) { Prefs.back = it; PlayService.live?.renewButtons(); PlayerWidget.refresh() }
        Choice("Вперёд, секунд", STEPS, Prefs.forward, { "$it" }) { Prefs.forward = it; PlayService.live?.renewButtons(); PlayerWidget.refresh() }
    }
    Block("После перерыва", "Книга сама отмотается назад, чтобы вспомнить, на чём остановились. Чем дольше перерыв, тем больше: через минуту на 3 секунды, через полчаса на 10, через несколько часов на 20, через сутки на 30. Если место выбрано вручную, книга начнёт точно с него.") {
        Choice("Отматывать назад", listOf(0, 10, 30), Prefs.rewind, { if (it == 0) "Не надо" else "До $it с" }) { Prefs.rewind = it }
    }
}

@Composable
fun SoundScreen(back: () -> Unit) = Page("Скорость", back) {
    Block("Для всех книг", "Если у книги выбрать свою скорость на экране проигрывателя, она запомнится только для этой книги.") {
        Choice("Обычная скорость", listOf(1f, 1.1f, 1.25f, 1.5f, 1.75f, 2f).let { if (Prefs.speed in it) it else (it + Prefs.speed).sorted() }, Prefs.speed, ::times) { Prefs.speed = it; PlayService.live?.sound(); if (Play.book?.speed == 0f) Play.speed = it }
        Toggle("Сокращать длинные паузы", "Тишина между фразами пропускается, голос не ускоряется", Prefs.silence) { Prefs.silence = it; PlayService.live?.sound() }
    }
}

@Composable
fun TimerScreen(back: () -> Unit) = Page("Таймер сна", back) {
    Block("Когда время выходит") {
        Toggle("Затихать перед остановкой", "Последние 30 секунд звук становится тише, потом книга отматывается на них назад. Таймер по главам не затихает", Prefs.fade) { Prefs.fade = it }
        Toggle("Встряхнуть, чтобы продолжить", "В последнюю минуту и ещё минуту после остановки", Prefs.shake) { Prefs.shake = it }
    }
    Block("Вечером", "Уснули под книгу: на экране проигрывателя появится кнопка возврата к месту, где включился таймер.") {
        Toggle("Включать таймер автоматически", "Если книга играет поздно вечером или ночью, до 6 утра. Выключенный кнопкой до утра не вернётся", Prefs.night) { Prefs.night = it }
        if (Prefs.night) {
            Choice("Начиная с", listOf(20, 21, 22, 23, 24), Prefs.nightFrom, { "${it % 24}:00" }) { Prefs.nightFrom = it }
            Choice("На сколько минут", listOf(15, 20, 30, 45, 60), Prefs.nightMin, { "$it" }) { Prefs.nightMin = it }
        }
    }
}

@Composable
fun HeadphonesScreen(back: () -> Unit) = Page("Наушники", back) {
    LifecycleResumeEffect(Unit) {
        Play.keys.clear(); Play.act {}; Play.testing = true
        onPauseOrDispose { Play.testing = false }
    }
    Block("Пауза и продолжение", "Работает и с погашенным экраном, и когда приложение закрыто. Сами касания настраиваются в приложении наушников. Вынули или отключили наушники: книга встаёт на паузу.") {
        Cell { Label("То же касание, что в YouTube", "На наушниках Huawei это двойное касание", Modifier.padding(18.dp, 13.dp)) }
    }
    Block("Другие жесты", "Какое касание их посылает, видно ниже, в проверке. Закладка ставится с коротким сигналом.") {
        Choice("«Следующий трек»", Head.entries, Prefs.headNext, { it.title }) { Prefs.headNext = it }
        Choice("«Предыдущий трек»", Head.entries, Prefs.headPrev, { it.title }) { Prefs.headPrev = it }
    }
    Block("Проверка", "Пока открыт этот экран, касания только показываются, книга на них не отвечает. Если ничего не появляется, включите книгу на несколько секунд: телефон отдаёт касания тому приложению, которое играло последним.") {
        Cell {
            Column(Modifier.fillMaxWidth().padding(18.dp, 13.dp), Arrangement.spacedBy(6.dp)) {
                Text("Коснитесь наушника", style = MaterialTheme.typography.titleMedium)
                if (Play.keys.isEmpty()) Text("Здесь появится, какой сигнал пришёл", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Play.keys.forEachIndexed { i, (at, key) ->
                    val what = when (key) {
                        KeyEvent.KEYCODE_MEDIA_NEXT -> "Следующий трек: ${Prefs.headNext.title.lowercase()}"
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "Предыдущий трек: ${Prefs.headPrev.title.lowercase()}"
                        KeyEvent.KEYCODE_MEDIA_PLAY -> "Продолжить"
                        KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> "Пауза"
                        else -> "Пауза или продолжение"
                    }
                    Text("${HOUR.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))}  $what", color = if (i == 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge.even)
                }
            }
        }
    }
}
private val HOUR = DateTimeFormatter.ofPattern("HH:mm:ss")

@Composable
fun LookScreen(back: () -> Unit) = Page("Оформление", back) {
    Spacer(Modifier.height(8.dp))
    Column(Modifier.clip(MaterialTheme.shapes.large), Arrangement.spacedBy(3.dp)) {
        Choice("Тема", ThemeMode.entries, Prefs.theme, { it.title }) { Prefs.theme = it }
        if (isDark()) Toggle("Совсем чёрный фон", "Экран тратит меньше заряда", Prefs.black) { Prefs.black = it }
        Toggle("Цвет от обложки", "Экран прослушивания окрашивается под книгу", Prefs.tinted) { Prefs.tinted = it }
        Choice("Размер текста", listOf(90, 100, 115, 130), Prefs.fontScale, { "$it%" }) { Prefs.fontScale = it }
    }
}

@Composable
fun FoldersScreen(back: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = back)
    LaunchedEffect(Unit) { Library.scan() }
    val bar = remember { SnackbarHostState() }; Messages(bar)
    Scaffold(snackbarHost = { SnackbarHost(bar) }, topBar = { TopAppBar({ Text("Папки с книгами") }, navigationIcon = { IconButton(back) { Ic(R.drawable.ic_arrow_back, "Назад") } }, actions = {
        if (Library.busy) CircularProgressIndicator(Modifier.padding(12.dp).size(22.dp), strokeWidth = 2.dp) else IconButton({ Library.scan(true) }) { Ic(R.drawable.ic_refresh, "Искать снова") }
    }) }) { pad ->
        val roots = Prefs.roots
        fun flip(d: String, on: Boolean) { Prefs.roots = if (on) roots + d else roots - d; Library.scan() }
        // The window of the phone: any folder, an empty one too, and a new one can be made there.
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
            if (u == null) return@rememberLauncherForActivityResult
            val d = runCatching { treeDir(u.authority, DocumentsContract.getTreeDocumentId(u)) }.getOrNull()
            val inside = d?.let { x -> Prefs.roots.firstOrNull { x.startsWith(it, true) } }
            Diag.i("Выбрана папка ${d ?: u.authority}")
            when {
                d == null -> Library.message = "Здесь книги не найти. Выберите обычную папку в памяти телефона"
                inside != null -> Library.message = if (inside.equals(d, true)) "Эта папка уже выбрана" else "Эта папка уже входит в «${inside.trimEnd('/')}»"
                else -> { Prefs.roots += d; Library.scan(true) }
            }
        }
        // A folder inside a chosen one is already taken.
        // Voice messages, calls and signals are not books: they go to the end of the list.
        val rest = Library.folders.filter { f -> roots.none { f.dir.startsWith(it) } }.sortedBy { f -> NOT_BOOKS.any { f.dir.contains(it, true) } }
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 28.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            item { Text("Книги берутся из отмеченных папок вместе со всеми вложенными. Одна папка с файлами считается одной книгой.", Modifier.padding(6.dp, 0.dp, 6.dp, 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(roots, { "r$it" }) { d -> val inside = Library.folders.filter { it.dir.startsWith(d) }; FolderRow(d, inside.sumOf { it.count }, inside.sumOf { it.ms }, true) { flip(d, it) } }
            item {
                FilledTonalButton({
                    runCatching { pick.launch(DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Audiobooks")) }
                        .onFailure { Diag.w("Окно выбора папки не открылось", it); Library.message = "Телефон не открыл окно выбора папки" }
                }, Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 52.dp)) { Ic(R.drawable.ic_add, null, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Выбрать другую папку") }
                Text("Можно и пустую: положите книги потом, они появятся в списке.", Modifier.padding(6.dp, 8.dp, 6.dp, 0.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            if (rest.isNotEmpty()) item { Text("Другие папки, где есть звук", Modifier.padding(6.dp, 24.dp, 6.dp, 10.dp), style = MaterialTheme.typography.titleLarge) }
            items(rest, { it.dir }) { f -> FolderRow(f.dir, f.count, f.ms, false) { flip(f.dir, it) } }
        }
    }
}

@Composable
private fun FolderRow(dir: String, count: Int, ms: Long, on: Boolean, set: (Boolean) -> Unit) = Surface({ set(!on) }, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, set); Label(dir.trimEnd('/').replace("/", " / "), if (count == 0) "Книг пока нет" else "${plural(count, "файл", "файла", "файлов")}, ${words(ms)}", Modifier.weight(1f))
    }
}

@Composable
fun HiddenScreen(back: () -> Unit) = Page("Убранные из списка", back) {
    val gone = Library.books.filter { it.hidden }
    if (gone.isEmpty()) Text("Убранных книг нет", Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    gone.forEach { b ->
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverPic(b, 240, 10.dp, Modifier.size(52.dp)); Label(b.title, b.author.ifEmpty { null }, Modifier.weight(1f).padding(horizontal = 12.dp))
            FilledTonalButton({ Store.hide(b.id, false); Library.reload() }) { Text("Вернуть") }
        }
    }
}

@Composable
fun StatsScreen(back: () -> Unit) = Page("Сколько слушаю", back) {
    val days = remember { Store.days() }
    val today = LocalDate.now()
    fun sum(n: Long) = days.filterKeys { it > today.minusDays(n) }.values.sum() * 1000L
    Block("Время прослушивания", "Считается настоящее время, а не длина записи: на скорости 2× час прослушивания это два часа книги.") {
        listOf("Сегодня" to sum(1), "За 7 дней" to sum(7), "За 30 дней" to sum(30), "Всего" to days.values.sum() * 1000L).forEach { (t, ms) ->
            Cell { Row(Modifier.padding(18.dp, 13.dp)) { Text(t, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(if (ms == 0L) "0 мин" else words(ms), style = MaterialTheme.typography.titleMedium.even) } }
        }
    }
    Block("Последние 7 дней") {
        Cell {
            val week = (6L downTo 0L).map { today.minusDays(it) }; val top = week.maxOf { days[it] ?: 0 }.coerceAtLeast(600)
            Row(Modifier.fillMaxWidth().padding(14.dp).height(190.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
                week.forEach { d ->
                    val s = days[d] ?: 0
                    Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.Bottom, Alignment.CenterHorizontally) {
                        Text(if (s == 0) "" else if (s < 60) "<1 м" else if (s < 3600) "${s / 60} м" else "${s / 3600}:%02d".format(s / 60 % 60), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        Surface(Modifier.padding(vertical = 5.dp).fillMaxWidth().height((3 + 118f * s / top).dp), shape = RoundedCornerShape(6.dp), color = if (d == today) Color(0xFFD9A441) else MaterialTheme.colorScheme.surfaceContainerHighest) {}
                        Text(d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag("ru")), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
