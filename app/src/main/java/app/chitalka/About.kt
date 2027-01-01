// About.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap

const val GPL_PAGE = "www.gnu.org/licenses/gpl-3.0.html" // without https:// it fits in one line
const val SOURCE_PAGE = "https://github.com/clipsd/chitalka"

/** The files of the folder license/legal, packed into the app. */
enum class Legal(val title: String, val note: String, val file: String) {
    LICENSE("Лицензия", "GNU GPL v3: простыми словами и полный текст", "LICENSE.ru.txt"),
    NAME("Название и значок", "Условия использования", "TRADEMARKS.txt"),
    PARTS("Сторонние компоненты", "Чужие части приложения, их авторы и лицензии", "THIRD-PARTY-NOTICES.txt"),
}

@Composable
fun AboutScreen(back: () -> Unit) {
    val c = LocalContext.current
    var open by remember { mutableStateOf<Legal?>(null) }
    BackHandler { if (open != null) open = null else back() }
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                { Text(open?.title ?: "О приложении") }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = { IconButton({ if (open != null) open = null else back() }) { Ic(R.drawable.ic_arrow_back, "Назад") } },
            )
        },
    ) { pad ->
        val o = open
        if (o != null) {
            val text = remember(o) { c.assets.open("legal/${o.file}").bufferedReader().use { it.readText() }.split(Regex("\n\\s*\n")) }
            SelectionContainer(Modifier.padding(top = pad.calculateTopPadding())) {
                LazyColumn(contentPadding = PaddingValues(18.dp, 4.dp, 18.dp, 24.dp + pad.calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(text) { p -> Text(linked(flow(p)) { openLink(c, it) }, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        } else Column(
            Modifier.verticalScroll(rememberScrollState()).padding(pad).padding(18.dp, 8.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
        ) {
            val icon = remember { c.packageManager.getApplicationIcon(c.packageName).toBitmap(256, 256).asImageBitmap() }
            Image(icon, null, Modifier.size(88.dp))
            Text("Читалка SD ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.headlineSmall)
            val dim = MaterialTheme.colorScheme.onSurfaceVariant
            Text("Аудиокниги из памяти телефона. Рекламы и сбора данных нет, в интернет приложение ходит только за своими обновлениями.", textAlign = TextAlign.Center, color = dim)
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(18.dp, 16.dp), Arrangement.spacedBy(10.dp)) {
                    Text("Разработчик", style = MaterialTheme.typography.titleLarge)
                    Text("© 2026 Sergey Dayneko (Сергей Дайнеко)", style = MaterialTheme.typography.bodyLarge)
                    Text(linked("Лицензия: GNU GPL версии 3 или более поздней. Полный текст ниже и на странице\n$GPL_PAGE") { openLink(c, it) })
                    Text(linked("Исходный код и новые версии:\n$SOURCE_PAGE") { openLink(c, it) })
                    Text("Приложение распространяется БЕЗ КАКИХ-ЛИБО ГАРАНТИЙ.", color = dim)
                }
            }
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(vertical = 6.dp)) {
                    Legal.entries.forEach { l ->
                        Column(Modifier.fillMaxWidth().clickable { open = l }.padding(18.dp, 11.dp)) {
                            Text(l.title, style = MaterialTheme.typography.bodyLarge)
                            Text(l.note, style = MaterialTheme.typography.bodyMedium, color = dim)
                        }
                    }
                }
            }
        }
    }
}

/** The licence texts are broken into lines for a wide sheet: on the phone the lines are joined again. */
private fun flow(p: String) = p.trim('\n').lines().map { it.trim() }.let { l ->
    if (l.count { it.length > 55 } >= l.size / 2 && l.none { it.startsWith("http") || it.contains(": http") || it.startsWith("Лицензия:") }) l.joinToString(" ") else l.joinToString("\n")
}
