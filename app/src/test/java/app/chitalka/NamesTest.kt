package app.chitalka

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.charset.Charset

class NamesTest {
    private fun f(path: String, title: String? = null, album: String? = null, artist: String? = null) =
        Found("uri:$path", path.substringBeforeLast('/') + "/", path.substringAfterLast('/'), 1000, 1, title, album, artist)
    private val root = listOf("Audiobooks/")

    @Test fun numbersInOrder() {
        assertEquals(listOf("1.mp3", "2.mp3", "10.mp3"), listOf("10.mp3", "2.mp3", "1.mp3").sortedWith(natural))
        assertEquals(listOf("Глава 02", "глава 3", "Глава 11"), listOf("Глава 11", "глава 3", "Глава 02").sortedWith(natural))
    }

    @Test fun folderIsBook() {
        val b = books(listOf(f("Audiobooks/Толстой - Война и мир/10.mp3"), f("Audiobooks/Толстой - Война и мир/9.mp3")), root).single()
        assertEquals("Война и мир", b.title); assertEquals("Толстой", b.author)
        assertEquals(listOf("9.mp3", "10.mp3"), b.files.map { it.name })
    }

    @Test fun disksAreOneBook() {
        val b = books(listOf(f("Audiobooks/Книга/CD2/01.mp3"), f("Audiobooks/Книга/CD1/01.mp3"), f("Audiobooks/Книга/Диск 10/01.mp3")), root).single()
        assertEquals("Книга", b.title)
        assertEquals(listOf("Audiobooks/Книга/CD1/", "Audiobooks/Книга/CD2/", "Audiobooks/Книга/Диск 10/"), b.files.map { it.dir })
    }

    @Test fun authorFolder() {
        val b = books(listOf(f("Audiobooks/Булгаков/Мастер и Маргарита/1.mp3"), f("Audiobooks/Булгаков/Белая гвардия/1.mp3")), root)
        assertEquals(listOf("Мастер и Маргарита" to "Булгаков", "Белая гвардия" to "Булгаков"), b.map { it.title to it.author })
    }

    @Test fun looseFiles() {
        val b = books(listOf(f("Audiobooks/Один.m4b", album = "Audiobooks"), f("Audiobooks/Два.mp3"), f("Audiobooks/a.mp3", album = "Сага"), f("Audiobooks/b.mp3", album = "Сага")), root)
        assertEquals(listOf("Один", "Два", "Сага"), b.map { it.title }); assertEquals(2, b[2].files.size)
    }

    @Test fun shelfOfM4b() = assertEquals(2, books(listOf(f("Audiobooks/Цикл/1.m4b", album = "Первая"), f("Audiobooks/Цикл/2.m4b", album = "Вторая")), root).size)

    @Test fun chosenFolderIsBook() {
        assertEquals("Книга", books(listOf(f("Download/Книга/1.mp3"), f("Download/Книга/CD2/1.mp3")), listOf("Download/Книга/")).single().title)
        assertTrue(books(listOf(f("Music/song.mp3")), root).isEmpty())
    }

    @Test fun oldTags() {
        val bad = String("Глава первая".toByteArray(Charset.forName("windows-1251")), Charsets.ISO_8859_1)
        assertEquals("Глава первая", tag(bad)); assertEquals("Глава", tag("Глава")); assertEquals("Café", tag("Café")); assertNull(tag("<unknown>"))
    }

    @Test fun zipNames() {
        val cp = Charset.forName("IBM866")
        assertEquals("Книга/Глава.mp3", zipName(String("Книга/Глава.mp3".toByteArray(cp), cp)))
        assertEquals("Книга/Глава.mp3", zipName(String("Книга/Глава.mp3".toByteArray(), cp)))
    }

    @Test fun zipFolders() {
        fun at(vararg n: String) = zipPlan(n.toList()).values.map { it.first + it.second }
        assertEquals(listOf("1.mp3", "2.mp3"), at("Книга/1.mp3", "Книга/2.mp3", "Книга/readme.txt", "__MACOSX/Книга/1.mp3"))
        assertEquals(listOf("CD1/1.mp3", "Том 2/1.mp3"), at("Книга/CD1/1.mp3", "Книга/Том 2/1.mp3"))
        assertEquals(listOf("Начало - 01.mp3", "Конец - 01.mp3"), at("К/Начало/01.mp3", "К/Конец/01.mp3"))
        assertEquals(listOf("x.mp3"), at("../../x.mp3"))
    }

    @Test fun common() {
        assertEquals("Мастер и Маргарита", commonName(listOf("Мастер и Маргарита - 01.mp3", "Мастер и Маргарита - 02.mp3")))
        assertEquals("Новая книга", commonName(listOf("01.mp3", "02.mp3"))); assertEquals("a b", folderName("a/../b").replace(" .. ", " "))
    }

    @Test fun nights() {
        assertTrue(atNight(23, 22)); assertTrue(atNight(3, 24)); assertTrue(!atNight(23, 24)); assertTrue(!atNight(12, 22)); assertTrue(!atNight(6, 22))
        assertEquals("340 МБ", bytes(340L shl 20)); assertEquals("1,5 ГБ", bytes(3L shl 29)); assertEquals("2 ГБ", bytes(2L shl 30))
    }

    @Test fun newNames() {
        assertEquals(mapOf("a/1.mp3" to "b/1.mp3", "a/2.mp3" to "b/2.mp3"), renamed(listOf("a/1.mp3" to 5L, "a/2.mp3" to 7L), listOf("b/1.mp3" to 5L, "b/2.mp3" to 7L)))
        // "1" became "2" and "2" became "3"; the third file is the same.
        assertEquals(mapOf("1" to "2", "2" to "3"), renamed(listOf("1" to 5L, "2" to 7L, "x" to 9L), listOf("2" to 5L, "3" to 7L, "x" to 9L)))
        // Another file in place of the old one, one more file added, one of two equal files gone: nobody is guessed.
        assertEquals(emptyMap<String, String>(), renamed(listOf("1" to 5L, "2" to 7L, "3" to 7L), listOf("1" to 6L, "4" to 7L, "2" to 8L)))
    }

    @Test fun whatIsNext() {
        fun b(id: Int, key: String, author: String = "", done: Boolean = false) = Book(id, key, key, author, 1, 1, 0, 0, 0, done, false, 0f, 0, null, Voice.PLAIN)
        val all = listOf(b(1, "Audiobooks/Цикл/Книга 1/", done = true), b(2, "Audiobooks/Цикл/Книга 10/"), b(3, "Audiobooks/Цикл/Книга 2/"), b(4, "Audiobooks/Другая/", "Чехов"), b(5, "Audiobooks/Цикл 2/Яма/", "Чехов"))
        assertEquals(3, nextBook(all[0], all)?.id); assertEquals(2, nextBook(all[2], all)?.id); assertNull(nextBook(all[1], all)); assertEquals(null, nextBook(all[4], all))
    }

    @Test fun texts() {
        assertEquals("1:02:05", clock(3_725_000)); assertEquals("5 ч 12 мин", words(18_720_000)); assertEquals("1,25×", times(1.25f)); assertEquals("2×", times(2f))
        assertEquals(0, rewindAfter(5000, 30)); assertEquals(10_000, rewindAfter(600_000, 30)); assertEquals(5000, rewindAfter(600_000, 5))
    }

    /** White letters on the colour of any cover are readable; the colour stays that of the cover. */
    @Test fun colours() {
        fun light(c: Int) = listOf(16 to .2126, 8 to .7152, 0 to .0722).sumOf { (s, k) -> ((c shr s and 255) / 255.0).let { if (it <= .04045) it / 12.92 else Math.pow((it + .055) / 1.055, 2.4) } * k }
        for (hue in 0 until 360 step 5) for (l in listOf(.32f, .41f, .47f, .50f, .55f)) {
            val c = Tint(hue.toFloat(), .105f).at(l)
            assertTrue("$hue $l", 1.05 / (light(c) + .05) >= 4.5)
        }
        assertEquals(Tint.PLAIN, tintOf(IntArray(100) { 0xFF777777.toInt() })); assertEquals(Tint.PLAIN, tintOf(IntArray(0)))
        // A little of strong blue on much white paper: the book is blue.
        val blue = tintOf(IntArray(100) { if (it < 15) 0xFF2040C0.toInt() else 0xFFFFFFFF.toInt() })
        assertTrue("$blue", blue.hue in 250f..280f)
        val yellow = tintOf(IntArray(100) { 0xFFE8C020.toInt() })
        assertTrue("$yellow", yellow.hue in 55f..72f)
        assertEquals(0xFFFFFFFF.toInt(), oklch(1f, 0f, 0f)); assertEquals(0xFF000000.toInt(), oklch(0f, 0f, 0f))
    }

    @Test fun shortWordsStayWithTheNext() {
        assertEquals("Мастер и\u00A0Маргарита", glued("Мастер и Маргарита")); assertEquals("Война", glued("Война")); assertEquals("Сказка о\u00A0рыбаке и\u00A0рыбке", glued("Сказка о рыбаке и рыбке"))
    }

    /** 44.1 kHz mono frames: 417 bytes at 128 kbps, 208 at 64. */
    private fun mp3(kbps: List<Int>, tag: String? = null): ByteArray = kbps.flatMapIndexed { i, k ->
        val f = ByteArray(if (k == 128) 417 else 208); f[0] = -1; f[1] = 0xFB.toByte(); f[2] = (if (k == 128) 0x90 else 0x50).toByte(); f[3] = 0xC0.toByte()
        if (i == 0) tag?.toByteArray()?.copyInto(f, 21)
        f.toList()
    }.toByteArray()

    @Test fun mp3Length() {
        val varied = List(5000) { if (it % 3 == 0) 128 else 64 }
        assertEquals(5000 * 1152 * 1000L / 44100, Mp3.count(mp3(varied).inputStream()))
        assertNull(Mp3.count(mp3(varied, "Xing").inputStream()))
        assertNull(Mp3.count(mp3(List(5000) { 64 }).inputStream()))
        assertNull(Mp3.count(ByteArray(300_000).inputStream()))
    }

    /** A folder may be chosen while it is still empty. */
    @Test fun chosenFolder() {
        val phone = "com.android.externalstorage.documents"; val loads = "com.android.providers.downloads.documents"
        assertEquals("Audiobooks/", treeDir(phone, "primary:Audiobooks")); assertEquals("Мои книги/Новые/", treeDir(phone, "primary:Мои книги/Новые"))
        assertEquals("Книги/", treeDir(phone, "1A2B-3C4D:Книги")); assertEquals("Documents/Книги/", treeDir(phone, "home:Книги")); assertEquals("Documents/", treeDir(phone, "home:"))
        assertEquals("Download/Книги/", treeDir(loads, "raw:/storage/emulated/0/Download/Книги")); assertEquals("Download/", treeDir(loads, "downloads"))
        assertNull(treeDir(phone, "primary:")); assertNull(treeDir(loads, "msd:123")); assertNull(treeDir("com.google.android.apps.docs.storage", "acc=1;doc=2")); assertNull(treeDir(null, "x"))
    }

    /** The author and the licence stand in every source file. */
    @Test fun headers() = File("src/main/java").walk().filter { it.extension == "kt" }.forEach {
        val top = it.readLines().take(4).joinToString("\n")
        assertTrue(it.name, "Sergey Dayneko" in top && "GPL-3.0-or-later" in top)
    }
}
