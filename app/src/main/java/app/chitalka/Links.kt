// Links.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration

/** A web address inside a text. */
data class Link(val range: IntRange, val url: String) {
    val site get() = url.substringAfter("://").removePrefix("www.").substringBefore('/').substringBefore('?')
}

private val ADDRESS = Regex(
    """(?<![\p{L}\d@._-])(?:(?:https?://|www\.)[^\s<>"«»]+""" +
        """|[a-z0-9][a-z0-9-]*(?:\.[a-z0-9-]+)*\.(?:com|ru|bg|org|net|eu|me|io|ua|de|be|gr|info|app|dev|tv|store|shop|online|site|page|link|ai)(?![\p{L}\d-])(?:[/?][^\s<>"«»]*)?)""",
    RegexOption.IGNORE_CASE,
)

fun links(text: String): List<Link> = ADDRESS.findAll(text).map { m ->
    var s = m.value.trimEnd('.', ',', ';', ':', '!', '?', '\'')
    if (s.endsWith(')') && '(' !in s) s = s.trimEnd(')')
    Link(m.range.first until m.range.first + s.length, if (s.startsWith("http", ignoreCase = true)) s else "https://$s")
}.toList()

fun openLink(c: Context, url: String) {
    runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Diag.w("Ссылка не открылась", it); Toast.makeText(c, "Ссылка не открылась", Toast.LENGTH_LONG).show() }
}

/** A text with its addresses made pressable. */
@Composable
fun linked(text: String, open: (String) -> Unit): AnnotatedString {
    val color = MaterialTheme.colorScheme.primary
    return remember(text, color) {
        buildAnnotatedString {
            append(text)
            links(text).forEach { l ->
                addLink(LinkAnnotation.Clickable(l.url, TextLinkStyles(SpanStyle(color, textDecoration = TextDecoration.Underline))) { open(l.url) }, l.range.first, l.range.last + 1)
            }
        }
    }
}
