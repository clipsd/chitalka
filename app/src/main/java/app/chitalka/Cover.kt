// Cover.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.text.LineBreaker
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.LruCache
import android.util.Size
import androidx.core.content.res.ResourcesCompat
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/** The picture of a book: the user's own, the one inside the files, or a drawn one with the name. */
object Cover {
    private const val SIDE = 800
    private val dir by lazy { File(App.ctx.filesDir, "covers").apply { mkdirs() } }
    private val own by lazy { File(App.ctx.filesDir, "own-covers").apply { mkdirs() } }
    private val cache = object : LruCache<String, Bitmap>(48 shl 20) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }
    /** Grows when a cover is changed by hand. */
    val version = mutableIntStateOf(0)

    suspend fun of(b: Book, side: Int = SIDE): Bitmap = withContext(Dispatchers.IO) { get(b, side) }

    fun get(b: Book, side: Int = SIDE): Bitmap {
        val key = "$side ${name(b)}"
        cache.get(key)?.let { return it }
        val cards = Prefs.cards
        val full = File(own, "${b.id}.jpg").takeIf { it.exists() }?.let(::read) ?: chosen(b)?.let { card(b, it) } ?: if (cards == Cards.ALL) card(b, byTurn(b)) else inside(b) ?: if (cards == Cards.NONE) drawn(b) else card(b, byTurn(b))
        val out = if (side < full.width) Bitmap.createScaledBitmap(full, side, side, true) else full
        cache.put(key, out)
        return out
    }

    private val tints = ConcurrentHashMap<String, Tint>()
    private fun name(b: Book) = "${b.id} ${b.title} ${b.author}"
    /** The colour, if it has already been found. */
    fun known(b: Book): Tint? = tints[name(b)]
    suspend fun tint(b: Book): Tint = known(b) ?: withContext(Dispatchers.IO) { findTint(b) }
    fun findTint(b: Book): Tint = tints.getOrPut(name(b)) {
        val small = Bitmap.createScaledBitmap(get(b, 240), 48, 48, true)
        tintOf(IntArray(48 * 48).also { small.getPixels(it, 0, 48, 0, 0, 48, 48) })
    }
    private fun forget() { cache.evictAll(); tints.clear() }

    fun jpeg(b: Book): ByteArray = ByteArrayOutputStream().also { get(b, 512).compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()

    private fun read(f: File) = runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE } }.getOrNull()

    private val locks = ConcurrentHashMap<Int, Any>()
    /** The card, the shelf and the colour ask at the same time: the first one takes the picture out, the others read the finished file. */
    private fun inside(b: Book): Bitmap? = synchronized(locks.getOrPut(b.id) { Any() }) { takeOut(b) }
    private fun takeOut(b: Book): Bitmap? {
        val f = File(dir, "${b.id}.jpg"); val none = File(dir, "${b.id}.none")
        if (f.exists()) return read(f)
        if (none.exists() && none.readText() == b.total.toString()) return null
        val t = Store.tracks(b.id).firstOrNull() ?: return null
        val got = runCatching { App.ctx.contentResolver.loadThumbnail(Uri.parse(t.uri), Size(SIDE, SIDE), null) }.getOrNull()?.let(::square)
        if (got == null) none.writeText(b.total.toString()) else save(got, f)
        return got
    }

    private fun save(b: Bitmap, f: File) {
        val half = File(f.path + ".new")
        half.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        half.renameTo(f)
    }

    /** The list shows squares. A nearly square picture is cut a little; a tall one, as of a paper book, stays whole on its own blurred background. */
    private fun square(src: Bitmap): Bitmap {
        val soft = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
        val less = minOf(soft.width, soft.height); val more = max(soft.width, soft.height); val side = minOf(more, SIDE)
        val brush = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888); val c = Canvas(out); val all = Rect(0, 0, side, side)
        val middle = Rect((soft.width - less) / 2, (soft.height - less) / 2, (soft.width + less) / 2, (soft.height + less) / 2)
        if (more < less * 1.18f) { c.drawBitmap(soft, middle, all, brush); return out }
        var blur = Bitmap.createBitmap(soft, middle.left, middle.top, less, less)
        // Down to a few dots and up again by small steps: the steps are not seen.
        for (n in intArrayOf(96, 24, 9, 14, 22, 34, 52, 80, 120, 180, 270)) blur = Bitmap.createScaledBitmap(blur, n, n, true)
        c.drawBitmap(blur, null, all, brush); c.drawColor(0x40000000)
        val w = side * soft.width / more; val h = side * soft.height / more
        c.drawBitmap(soft, null, Rect((side - w) / 2, (side - h) / 2, (side + w) / 2, (side + h) / 2), brush)
        return out
    }

    fun set(c: Context, b: Book, u: Uri): Boolean = runCatching {
        val pic = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, u)) { d, i, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetSampleSize(max(1, minOf(i.size.width, i.size.height) / SIDE))
        }
        save(square(pic), File(own, "${b.id}.jpg")); File(own, "${b.id}.place").delete(); forget()
    }.onFailure { Diag.w("Обложка не прочитана", it) }.isSuccess

    fun isOwn(b: Book) = File(own, "${b.id}.jpg").exists() || File(own, "${b.id}.place").exists()
    fun reset(b: Book) { File(own, "${b.id}.jpg").delete(); File(own, "${b.id}.place").delete(); renew() }
    /** After a change for many books: everything that shows covers takes them anew. */
    fun renew() { forget(); version.intValue++; PlayService.live?.dress(); PlayerWidget.refresh() }

    // Cards of countries.

    private fun byTurn(b: Book) = PLACES[(b.id - 1).mod(PLACES.size)]
    private fun chosen(b: Book): Place? = File(own, "${b.id}.place").takeIf { it.exists() }?.readText()?.let { c -> PLACES.firstOrNull { it.code == c } }
    /** The country on the cover now; null: another picture is there. */
    fun place(b: Book): Place? = if (File(own, "${b.id}.jpg").exists()) null else chosen(b) ?: byTurn(b).takeIf { Prefs.cards == Cards.ALL || Prefs.cards == Cards.MISSING && !File(dir, "${b.id}.jpg").exists() }
    fun setPlace(b: Book, p: Place) { File(own, "${b.id}.place").writeText(p.code); File(own, "${b.id}.jpg").delete(); renew() }

    fun view(p: Place, side: Int = SIDE): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(App.ctx.resources, p.pic)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.setTargetSize(side, side) }

    private fun card(b: Book, p: Place): Bitmap {
        val pic = view(p); val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888); val c = Canvas(out); val brush = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val words = Words(b, if (p.dark) 0xFF24180F.toInt() else LIGHT)
        // A long name pushes the land down; above it goes the same sky upside down, so the strokes of the brush do not break.
        val down = (words.end + 30 - p.top).coerceIn(0, 250)
        if (down > 0) { c.save(); c.scale(1f, -1f, 0f, down / 2f); c.drawBitmap(pic, Rect(0, 0, SIDE, minOf(down, p.top - 24)), Rect(0, 0, SIDE, down), brush); c.restore() }
        c.drawBitmap(pic, 0f, down.toFloat(), brush)
        c.drawRect(0f, 590f, SIDE.toFloat(), SIDE.toFloat(), Paint().apply { shader = LinearGradient(0f, 590f, 0f, SIDE.toFloat(), 0, 0xC0000000.toInt(), Shader.TileMode.CLAMP) })
        words.draw(c)
        c.drawText(p.name, 62f, 744f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LIGHT; textSize = 50f; typeface = ResourcesCompat.getFont(App.ctx, R.font.inter_medium) })
        return out
    }
    private const val LIGHT = 0xFFFBF4E6.toInt()

    /** The author and the name of a book at the top of a cover. The name grows smaller until it fits. */
    private class Words(b: Book, private val ink: Int) {
        private fun line(s: String, size: Float, font: Int, lines: Int) = StaticLayout.Builder.obtain(s, 0, s.length, TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textSize = size; typeface = ResourcesCompat.getFont(App.ctx, font); letterSpacing = if (lines > 1) -.012f else 0f
        }, SIDE - 124).setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED).setIncludePad(false).setLineSpacing(0f, .94f).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build()
        private val author = b.author.takeIf { it.isNotEmpty() }?.let { line(it, 40f, R.font.inter_medium, 1) }
        private val title: StaticLayout
        private val top = if (author == null) 84f else 140f
        val end get() = (top + title.height).toInt()
        init {
            val name = glued(b.title); val longest = name.split(' ', '\u00A0', '-').maxBy { it.length }
            var size = 118f
            var t = line(name, size, R.font.serif_semibold, 9)
            while (size > 54f && (t.height > 260 || t.paint.measureText(longest) > SIDE - 124)) { size -= 6f; t = line(name, size, R.font.serif_semibold, 9) }
            if (t.height > 260) t = line(name, size, R.font.serif_semibold, 6)
            title = t
        }
        fun draw(c: Canvas) {
            author?.let { c.save(); c.translate(64f, 66f); it.draw(c); c.restore() }
            c.save(); c.translate(62f, top); title.draw(c); c.restore()
        }
    }

    // Drawn covers: one series of a publishing house, each book with its own paper and ornament.

    private class Paper(back: Long, ink: Long, mark: Long) { val back = back.toInt(); val ink = ink.toInt(); val mark = mark.toInt() }
    private val papers = listOf(
        Paper(0xFF23395B, 0xFFF2E9DA, 0xFFE4A24B), Paper(0xFF7A2E2A, 0xFFF6E8D8, 0xFFE8B08A), Paper(0xFF2F5D50, 0xFFEFEBDD, 0xFFD9C26A), Paper(0xFFD9A441, 0xFF2A2118, 0xFF8C3B20),
        Paper(0xFF5B3E66, 0xFFF3E9EE, 0xFFE59A7D), Paper(0xFF2E6E85, 0xFFF1ECE0, 0xFFF0C46C), Paper(0xFFB5533C, 0xFFFBEFE2, 0xFF3A2430), Paper(0xFF3F4A3A, 0xFFF0EBDC, 0xFFC9793F),
    )

    private fun drawn(b: Book): Bitmap {
        val p = papers[b.id.mod(papers.size)]
        val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        ornament(c, p, (b.id / papers.size + b.id).mod(5))
        Words(b, p.ink).draw(c)
        return out
    }

    /** Only an ornament: for the first screen, where there are no books yet. */
    fun blank(i: Int, side: Int): Bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { val c = Canvas(it); c.scale(side / SIDE.toFloat(), side / SIDE.toFloat()); ornament(c, papers[i], i) }

    private fun ornament(c: Canvas, p: Paper, kind: Int) {
        val s = SIDE.toFloat(); val brush = Paint(Paint.ANTI_ALIAS_FLAG)
        fun with(color: Int) = brush.apply { this.color = color }
        c.drawRect(0f, 0f, s, s, with(p.back))
        when (kind) {
            0 -> listOf(410f, 300f, 195f, 92f).forEachIndexed { i, r -> c.drawCircle(s, s, r, with(if (i % 2 == 0) p.mark else p.back)) }
            1 -> { c.drawCircle(585f, 590f, 128f, with(p.ink)); c.drawRect(0f, 590f, s, s, with(p.mark)) }
            2 -> intArrayOf(168, 236, 132, 272, 204, 156, 246).forEachIndexed { i, h -> c.drawRoundRect(62f + i * 98, s - h, 62f + i * 98 + 78, s + 20, 7f, 7f, with(if (i % 3 == 0) p.ink else p.mark)) }
            3 -> for (i in 0..3) c.drawPath(Path().apply { val y = 592f + i * 56; moveTo(0f, y); for (k in 0 until 4) { quadTo(k * 200f + 50, y - 62, k * 200f + 100, y); quadTo(k * 200f + 150, y + 62, k * 200f + 200, y) }; lineTo(s, s); lineTo(0f, s); close() }, with(if (i % 2 == 0) p.mark else p.back))
            else -> for (row in 0..1) for (k in -1..4) listOf(100f, 68f, 36f).forEachIndexed { i, r -> c.drawCircle(k * 200f + 100 * row + 100, 660f + row * 110, r, with(if (i % 2 == 0) p.mark else p.back)) }
        }
    }
}
