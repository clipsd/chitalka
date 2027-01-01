// Theme.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// The shelf is quiet: paper and ink. All the colour on the screen comes from the covers of the books.

private val Sans = FontFamily(Font(R.font.inter_regular), Font(R.font.inter_medium, FontWeight.Medium), Font(R.font.inter_semibold, FontWeight.SemiBold))
/** For the names of books and of screens only. */
private val Serif = FontFamily(Font(R.font.serif_semibold, FontWeight.SemiBold))

private val Letters = Typography().run {
    fun TextStyle.sans(weight: FontWeight? = fontWeight) = copy(fontFamily = Sans, fontWeight = weight, letterSpacing = 0.sp)
    fun TextStyle.book(size: Float, line: Float) = copy(fontFamily = Serif, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = line.sp, letterSpacing = (-.01).em)
    Typography(
        displayLarge.sans(), displayMedium.sans(FontWeight.SemiBold), displaySmall.sans(FontWeight.SemiBold),
        headlineLarge.book(32f, 37f), headlineMedium.book(31f, 36f), headlineSmall.book(26f, 30f),
        titleLarge.book(22f, 26f), titleMedium.sans(FontWeight.Medium), titleSmall.book(16.5f, 20f),
        bodyLarge.sans(), bodyMedium.sans(), bodySmall.sans(), labelLarge.sans(FontWeight.Medium), labelMedium.sans(FontWeight.Medium), labelSmall.sans(FontWeight.Medium),
    )
}
/** Digits of one width: a running clock does not tremble. */
val TextStyle.even get() = copy(fontFeatureSettings = "tnum")

private val PAPER = lightColorScheme(
    primary = Color(0xFF1A1918), onPrimary = Color(0xFFFBFAF7), primaryContainer = Color(0xFFE9E5D9), onPrimaryContainer = Color(0xFF1A1918),
    secondary = Color(0xFF3B3A36), onSecondary = Color(0xFFFBFAF7), secondaryContainer = Color(0xFFECE9E0), onSecondaryContainer = Color(0xFF1A1918),
    tertiary = Color(0xFF3F66B8), onTertiary = Color.White, background = Color(0xFFF7F5F0), onBackground = Color(0xFF1A1918),
    surface = Color(0xFFF7F5F0), onSurface = Color(0xFF1A1918), surfaceVariant = Color(0xFFECE9E0), onSurfaceVariant = Color(0xFF5F5D56), surfaceTint = Color(0xFF1A1918),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFFBFAF7), surfaceContainerHigh = Color(0xFFF1EEE6), surfaceContainerHighest = Color(0xFFE6E2D7),
    outline = Color(0xFF85827A), outlineVariant = Color(0xFFDCD8CC), error = Color(0xFFB8382C), onError = Color.White, errorContainer = Color(0xFFFADFDB), onErrorContainer = Color(0xFF5A150E),
    inverseSurface = Color(0xFF2B2A27), inverseOnSurface = Color(0xFFF3F1EA), inversePrimary = Color(0xFFF2D7A8),
)
/** Warm, not black. */
private val EVENING = darkColorScheme(
    primary = Color(0xFFF3F1EA), onPrimary = Color(0xFF201F1D), primaryContainer = Color(0xFF454139), onPrimaryContainer = Color(0xFFF3F1EA),
    secondary = Color(0xFFD8D5CB), onSecondary = Color(0xFF201F1D), secondaryContainer = Color(0xFF3D3A35), onSecondaryContainer = Color(0xFFF3F1EA),
    tertiary = Color(0xFF8FB0F0), onTertiary = Color(0xFF14233F), background = Color(0xFF201F1D), onBackground = Color(0xFFF3F1EA),
    surface = Color(0xFF201F1D), onSurface = Color(0xFFF3F1EA), surfaceVariant = Color(0xFF35332F), onSurfaceVariant = Color(0xFFB8B5AB), surfaceTint = Color(0xFFF3F1EA),
    surfaceContainerLowest = Color(0xFF1A1917), surfaceContainerLow = Color(0xFF2B2A27), surfaceContainer = Color(0xFF2B2A27), surfaceContainerHigh = Color(0xFF37352F), surfaceContainerHighest = Color(0xFF45423B),
    outline = Color(0xFF928F85), outlineVariant = Color(0xFF47443D), error = Color(0xFFF08A80), onError = Color(0xFF3B1613), errorContainer = Color(0xFF5A211B), onErrorContainer = Color(0xFFFADFDB),
    inverseSurface = Color(0xFFF3F1EA), inverseOnSurface = Color(0xFF201F1D), inversePrimary = Color(0xFF6A4B12),
)

/** White letters on the colour of the cover. */
private fun coloured(t: Tint): ColorScheme {
    fun c(l: Float, k: Float = 1f) = Color(t.at(l, k))
    val soft = c(.88f, .25f); val ink = c(.27f)
    return darkColorScheme(
        primary = Color.White, onPrimary = ink, primaryContainer = c(.50f), onPrimaryContainer = Color.White, secondary = soft, onSecondary = ink, secondaryContainer = c(.49f), onSecondaryContainer = Color.White,
        tertiary = soft, onTertiary = ink, background = c(.32f), onBackground = Color.White, surface = c(.32f), onSurface = Color.White, surfaceVariant = c(.45f), onSurfaceVariant = soft, surfaceTint = Color.White,
        surfaceContainerLowest = c(.27f), surfaceContainerLow = c(.36f), surfaceContainer = c(.35f), surfaceContainerHigh = c(.40f), surfaceContainerHighest = c(.46f),
        outline = c(.74f, .5f), outlineVariant = c(.50f, .8f), error = Color(oklch(.86f, .07f, 25f)), onError = ink, inverseSurface = Color.White, inverseOnSurface = ink, inversePrimary = c(.45f),
    )
}

@Composable
fun isDark() = when (Prefs.theme) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isDark()
    val ctx = LocalContext.current
    val scheme = if (!dark) PAPER else if (Prefs.black) EVENING.copy(background = Color.Black, surface = Color.Black, surfaceContainerLow = Color(0xFF1B1A18), surfaceContainer = Color(0xFF1B1A18)) else EVENING
    // Through the settings of the phone, so that large letters grow less than small ones, as everywhere in Android.
    val conf = LocalConfiguration.current; val size = Prefs.fontScale
    val density = remember(conf, size) { Density(ctx.createConfigurationContext(Configuration(conf).apply { fontScale = conf.fontScale * size / 100f })) }
    CompositionLocalProvider(LocalDensity provides density) {
        MaterialTheme(
            colorScheme = scheme, typography = Letters,
            shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(30.dp)),
            content = content,
        )
    }
}

/** The colour of the book; changes softly when another book is opened. */
@Composable
fun rememberTint(b: Book): Tint {
    val v = Cover.version.intValue
    val t by produceState(Cover.known(b), b.id, b.title, b.author, b.total, v) { value = Cover.tint(b) }
    return t ?: Tint.PLAIN
}

/** Everything inside is painted in the colour of the book. */
@Composable
fun BookTheme(t: Tint, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = remember(t) { coloured(t) }, shapes = MaterialTheme.shapes, typography = MaterialTheme.typography) { CompositionLocalProvider(LocalContentColor provides Color.White, content = content) }

/** The background of the player: lighter at the top, as light falls. */
@Composable
fun bookPaper(t: Tint): Brush {
    val top by animateColorAsState(Color(t.at(.45f)), tween(350)); val low by animateColorAsState(Color(t.at(.31f)), tween(350))
    return Brush.verticalGradient(listOf(top, low))
}
