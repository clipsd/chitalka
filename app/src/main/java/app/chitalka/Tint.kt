// Tint.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** The colour of a book, taken from its cover. Only the hue and the strength; the lightness is chosen by the place on the screen, so that white letters are always readable. */
data class Tint(val hue: Float, val chroma: Float) {
    /** [light]: 0 black, 1 white. [k]: how strong against the usual. */
    fun at(light: Float, k: Float = 1f) = oklch(light, chroma * k, hue)

    companion object {
        /** A grey cover, or not known yet. */
        val PLAIN = Tint(75f, .014f)
    }
}

/** A colour by lightness, strength and hue in OKLCH: equal numbers look equally light to the eye, unlike in HSL. Too strong for a screen: made weaker, not lighter. */
fun oklch(l: Float, chroma: Float, hue: Float): Int {
    val a = cos(Math.toRadians(hue.toDouble())); val b = sin(Math.toRadians(hue.toDouble()))
    var c = chroma.toDouble()
    while (true) {
        val x = (l + .3963377774 * a * c + .2158037573 * b * c).pow(3)
        val y = (l - .1055613458 * a * c - .0638541728 * b * c).pow(3)
        val z = (l - .0894841775 * a * c - 1.2914855480 * b * c).pow(3)
        val rgb = doubleArrayOf(4.0767416621 * x - 3.3077115913 * y + .2309699292 * z, -1.2684380046 * x + 2.6097574011 * y - .3413193965 * z, -.0041960863 * x - .7034186147 * y + 1.7076147010 * z)
        if (c < .002 || rgb.all { it in -.0005..1.0005 }) return rgb.fold(0xFF) { sum, v ->
            val s = v.coerceIn(0.0, 1.0).let { if (it <= .0031308) 12.92 * it else 1.055 * it.pow(1 / 2.4) - .055 }
            sum shl 8 or Math.round(s * 255).toInt()
        }
        c *= .94
    }
}

/** Lightness and the two axes of colour. */
private fun oklab(p: Int): DoubleArray {
    fun lin(v: Int) = ((v and 255) / 255.0).let { s -> if (s <= .04045) s / 12.92 else ((s + .055) / 1.055).pow(2.4) }
    val r = lin(p shr 16); val g = lin(p shr 8); val b = lin(p)
    val x = cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b)
    val y = cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b)
    val z = cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b)
    return doubleArrayOf(.2104542553 * x + .7936177850 * y - .0040720468 * z, 1.9779984951 * x - 2.4285922050 * y + .4505937099 * z, .0259040371 * x + .7827717662 * y - .8086757660 * z)
}

/** The colour that a cover is remembered by: the hue with the most of strong colour in it, not the average, which is always mud. */
fun tintOf(pixels: IntArray): Tint {
    val bins = 24
    val sum = DoubleArray(bins); val a = DoubleArray(bins); val b = DoubleArray(bins)
    var strong = 0.0
    for (p in pixels) {
        val (l, x, y) = oklab(p)
        val c = hypot(x, y)
        // Nearly black and nearly white have a hue only on paper.
        if (l !in .16..<.95 || c < .02) continue
        val i = (Math.toDegrees(atan2(y, x)).mod(360.0) / 360 * bins).toInt().coerceAtMost(bins - 1)
        sum[i] += c; a[i] += x * c; b[i] += y * c; strong += c
    }
    if (pixels.isEmpty() || strong / pixels.size < .012) return Tint.PLAIN
    val best = (0 until bins).maxBy { i -> sum[i] + .6 * (sum[(i + 1) % bins] + sum[(i + bins - 1) % bins]) }
    val near = listOf(best, (best + 1) % bins, (best + bins - 1) % bins)
    val x = near.sumOf { a[it] }; val y = near.sumOf { b[it] }; val w = near.sumOf { sum[it] }
    val hue = Math.toDegrees(atan2(y, x)).mod(360.0).toFloat()
    // Dark yellow is the colour of a swamp: the yellow covers go to warm brown.
    return Tint(if (hue in 66f..118f) 58f + (hue - 66f) * .25f else hue, (hypot(x, y) / w).toFloat().coerceIn(.035f, .105f))
}
