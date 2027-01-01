// Mp3.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.net.Uri
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.SeekMap
import java.io.InputStream
import kotlin.math.abs

/**
 * The true length of an mp3 file. A file of variable bitrate without a table of contents is measured by the phone from its
 * first second, and a book of five hours turns into three. Such a file is counted frame by frame.
 */
object Mp3 {
    private val V1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
    private val V2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
    private val RATE = intArrayOf(44100, 48000, 32000, 0)

    private class In(val s: InputStream) {
        val buf = ByteArray(1 shl 18); var at = 0; var end = 0
        /** At least [n] bytes ahead, if the file has them. */
        fun need(n: Int): Boolean {
            if (end - at >= n) return true
            System.arraycopy(buf, at, buf, 0, end - at); end -= at; at = 0
            while (end < n) { val r = s.read(buf, end, buf.size - end); if (r < 0) return false; end += r }
            return true
        }
        fun u(i: Int) = buf[at + i].toInt() and 255
        fun skip(n: Long): Boolean { var left = n; while (left > 0) { if (end == at && !need(1)) return false; val k = minOf(left, (end - at).toLong()).toInt(); at += k; left -= k }; return true }
        fun has(word: String, i: Int) = word.indices.all { u(i + it) == word[it].code }
    }

    /** Milliseconds, or null when the phone's own answer is right: there is a table, or the bitrate is constant. */
    fun count(stream: InputStream): Long? {
        val f = In(stream)
        while (f.need(10) && f.has("ID3", 0)) if (!f.skip(10L + (f.u(6) shl 21 or (f.u(7) shl 14) or (f.u(8) shl 7) or f.u(9)))) return null
        var us = 0.0; var frames = 0; var first = -1; var varies = false; var lost = 0
        while (f.need(4)) {
            val version = f.u(1) shr 3 and 3; val layer = f.u(1) shr 1 and 3
            val rate = RATE[f.u(2) shr 2 and 3] / when (version) { 3 -> 1; 2 -> 2; else -> 4 }
            val kbps = (if (version == 3) V1 else V2)[f.u(2) shr 4]
            if (f.u(0) != 255 || f.u(1) shr 5 != 7 || version == 1 || layer != 1 || rate == 0 || kbps == 0) {
                if (++lost > 200_000) return null
                f.skip(1); continue
            }
            val samples = if (version == 3) 1152 else 576
            val size = samples / 8 * kbps * 1000 / rate + (f.u(2) shr 1 and 1)
            if (frames == 0) {
                if (!f.need(minOf(size, 200)) || size < 60) return null
                val mono = f.u(3) shr 6 == 3
                val x = 4 + if (version == 3) (if (mono) 17 else 32) else (if (mono) 9 else 17)
                if (f.has("Xing", x) || f.has("Info", x) || f.has("VBRI", 36)) return null
            }
            if (first < 0) first = kbps else if (kbps != first) varies = true
            us += samples * 1e6 / rate; frames++; lost = 0
            if (frames == 3000 && !varies) return null
            if (!f.skip(size.toLong())) break
        }
        return if (varies) (us / 1000).toLong() else null
    }
}

/** Tells the player the true length of the files counted by [Mp3]: it makes the same mistake and takes the rest of the book for the end. */
class TrueLength(private val inner: ExtractorsFactory) : ExtractorsFactory {
    override fun createExtractors() = inner.createExtractors()
    override fun createExtractors(uri: Uri, headers: Map<String, List<String>>): Array<Extractor> {
        val us = (Play.tracks.firstOrNull { it.uri == uri.toString() && it.path.endsWith(".mp3", true) }?.ms ?: 0) * 1000
        val all = inner.createExtractors(uri, headers)
        return if (us <= 0) all else Array(all.size) { Longer(all[it], us) }
    }

    private class Longer(val e: Extractor, val us: Long) : Extractor by e {
        override fun init(output: ExtractorOutput) = e.init(object : ExtractorOutput by output {
            override fun seekMap(m: SeekMap) = output.seekMap(if (!m.isSeekable || abs(m.durationUs - us) < us / 50) m else object : SeekMap by m { override fun getDurationUs() = us })
        })
        // Default methods of a Java interface are not passed on by "by".
        override fun getUnderlyingImplementation(): Extractor = e.underlyingImplementation
        override fun getSniffFailureDetails() = e.sniffFailureDetails
    }
}
