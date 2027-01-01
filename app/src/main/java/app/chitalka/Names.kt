// Names.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** One audio file as the phone lists it. [dir] ends with a slash: "Audiobooks/Автор/Книга/". */
class Found(
    val uri: String, val dir: String, val name: String, val ms: Long, val size: Long,
    val title: String? = null, val album: String? = null, val artist: String? = null,
) {
    val path get() = dir + name
    val ext get() = name.substringAfterLast('.', "").lowercase()
    val bare get() = name.substringBeforeLast('.')
}

/** The files of one book, in the order of reading. */
class Group(val key: String, val title: String, val author: String, val files: List<Found>)

/** "2.mp3" goes before "10.mp3": numbers are compared as numbers. */
val natural = Comparator<String> { a, b ->
    var i = 0; var j = 0
    while (i < a.length && j < b.length) {
        if (a[i].isDigit() && b[j].isDigit()) {
            val x = a.drop(i).takeWhile { it.isDigit() }; val y = b.drop(j).takeWhile { it.isDigit() }
            val n = x.trimStart('0'); val m = y.trimStart('0')
            val c = if (n.length != m.length) n.length - m.length else n.compareTo(m)
            if (c != 0) return@Comparator c
            i += x.length; j += y.length
        } else {
            val c = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
            if (c != 0) return@Comparator c
            i++; j++
        }
    }
    (a.length - i) - (b.length - j)
}

private val part = Regex("""^(cd|dvd|disc|disk|диск|кассета|том|vol|volume|part|pt|часть|ч)?[\s._№#-]*\d{1,3}([\s._-]*(cd|disc|disk|диск|часть|part))?$""", RegexOption.IGNORE_CASE)

/** "CD1", "Диск 2", "Часть 03", "2": a piece of the book in the folder above. */
fun isPart(folder: String) = part.matches(folder.trim())

/** Old Russian tags are written in Windows-1251 and come out as "Ãëàâà 1". Null: nothing useful is written there. */
fun tag(s: String?): String? {
    val t = s?.trim().orEmpty()
    if (t.isEmpty() || t.equals("<unknown>", true) || t.equals("unknown", true)) return null
    val odd = t.count { it in '\u0080'..'\u00ff' }
    if (odd < 2 || odd * 2 < t.count { it.isLetter() } || t.any { it > '\u00ff' }) return t
    return String(t.toByteArray(Charsets.ISO_8859_1), Charset.forName("windows-1251"))
}

private fun last(dir: String) = dir.trimEnd('/').substringAfterLast('/')
private fun up(dir: String) = dir.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
private fun depth(dir: String) = dir.count { it == '/' }

/** The folder chosen in the window of the phone, as the list of files knows it: "primary:Books/Мои" is "Books/Мои/". Null: not a folder of the phone or the whole memory at once. */
fun treeDir(authority: String?, id: String): String? {
    val path = when (authority) {
        "com.android.externalstorage.documents" -> if (id.startsWith("home:")) "Documents/" + id.substringAfter(':') else id.substringAfter(':', "")
        "com.android.providers.downloads.documents" -> when {
            id == "downloads" -> "Download"
            id.startsWith("raw:") -> id.substringAfter(':').removePrefix("/storage/emulated/0").removePrefix("/sdcard")
            else -> ""
        }
        else -> ""
    }.trim('/')
    return if (path.isEmpty()) null else "$path/"
}

/** Folders into books. [roots]: the folders the user keeps books in. */
fun books(files: List<Found>, roots: Collection<String>): List<Group> {
    val out = LinkedHashMap<String, Triple<String, String?, MutableList<Found>>>() // key: title, author, files
    val byDir = files.groupBy { it.dir }
    // Several .m4b in one folder are several books, each with its own name inside.
    val shelf = byDir.filterValues { l -> l.size > 1 && l.all { it.ext == "m4b" } && l.map { tag(it.album) ?: it.name }.distinct().size == l.size }.keys
    for (f in files) {
        val root = roots.filter { f.dir.startsWith(it) }.maxByOrNull { it.length } ?: continue
        val common = depth(root) == 1 // "Audiobooks/", "Download/": a place for many books, not a book
        var dir = f.dir
        while (dir != root && isPart(last(dir)) && !(up(dir) == root && common)) dir = up(dir)
        val album = tag(f.album)?.takeIf { it != last(f.dir) }
        val (key, title, author) = when {
            f.dir in shelf -> Triple(f.path, album ?: f.bare, tag(f.artist))
            dir == root && common ->
                if (album != null) Triple("$dir#$album", album, tag(f.artist)) else Triple(f.path, f.bare, tag(f.artist))
            else -> Triple(dir, last(dir), tag(f.artist) ?: up(dir).takeIf { it.length > root.length }?.let { last(it) })
        }
        out.getOrPut(key) { Triple(title, author, mutableListOf()) }.third += f
    }
    return out.map { (key, v) ->
        val l = v.third.sortedWith { a, b -> natural.compare(a.path, b.path) }
        val name = v.first.replace('_', ' ').trim()
        // "Автор - Название" is how most downloaded folders are called.
        val cut = Regex("""\s+[-–—]\s+""").find(name)?.takeIf { !name.substring(0, it.range.first).all { c -> c.isDigit() || c == '.' } }
        if (cut == null) Group(key, name, v.second.orEmpty(), l)
        else Group(key, name.substring(cut.range.last + 1), name.substring(0, cut.range.first), l)
    }
}

/** Names of the chapters when every file is a chapter: the names inside, if they are there and all differ, or the names of the files. */
fun chapterNames(files: List<Found>): List<String> {
    val inside = files.map { tag(it.title) }
    return if (files.size > 1 && inside.all { it != null } && inside.distinct().size == files.size) inside.map { it!! }
    else files.map { it.bare.replace('_', ' ').trim() }
}

/** A name for the files being added: what they have in common. */
fun commonName(names: List<String>): String {
    val bare = names.map { it.substringBeforeLast('.').replace('_', ' ') }
    val p = if (bare.size == 1) bare[0] else bare.reduce { a, b -> a.commonPrefixWith(b) }.replace(Regex("""(глава|часть|chapter|part|диск|cd)?[\s\d.,()\[\]#№-]*$""", RegexOption.IGNORE_CASE), "")
    return folderName(p).ifEmpty { "Новая книга" }
}

/** Good for a folder of the phone. */
fun folderName(s: String) = s.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").replace(Regex("""\s+"""), " ").trim(' ', '.').take(100).trim()

/** Zip archives made in Russia name files in CP866 or UTF-8 and do not say which. [s] has been read as CP866. */
fun zipName(s: String): String {
    if (s.all { it < '\u0080' }) return s
    val cp = Charset.forName("IBM866")
    if (!cp.newEncoder().canEncode(s)) return s
    return try { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(s.toByteArray(cp))).toString() } catch (_: CharacterCodingException) { s }
}

/**
 * Where the files of an archive go: its name inside to the folder and the name of the new file.
 * The outer folder repeats the name of the book and is dropped; "CD1" stays a folder; any other folder goes into the name of the file.
 */
fun zipPlan(names: List<String>): Map<String, Pair<String, String>> {
    val all = names.associateWith { n -> zipName(n).split('/', '\\').map(::folderName).filter { it.isNotEmpty() } }
        .filterValues { p -> p.isNotEmpty() && p.first() != "__MACOSX" && p.last().substringAfterLast('.', "").lowercase() in AUDIO }
    if (all.isEmpty()) return emptyMap()
    val outer = all.values.map { it.dropLast(1) }.reduce { a, b -> a.zip(b).takeWhile { (x, y) -> x == y }.map { it.first } }.size
    return all.mapValues { (_, p) ->
        val dirs = p.dropLast(1).drop(outer)
        if (dirs.all(::isPart)) dirs.joinToString("") { "$it/" } to p.last() else "" to (dirs + p.last()).joinToString(" - ")
    }
}

val AUDIO = mapOf(
    "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "m4b" to "audio/mp4", "aac" to "audio/aac", "ogg" to "audio/ogg", "oga" to "audio/ogg",
    "opus" to "audio/ogg", "flac" to "audio/flac", "wav" to "audio/x-wav", "mka" to "audio/x-matroska",
)

/** 3725000: "1:02:05". */
fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** 18720000: "5 ч 12 мин". */
fun words(ms: Long): String {
    val m = ms.coerceAtLeast(0) / 60_000
    return when { m < 1 -> "меньше минуты"; m < 60 -> "$m мин"; m % 60 == 0L -> "${m / 60} ч"; else -> "${m / 60} ч ${m % 60} мин" }
}

/** 356515840: "340 МБ". */
fun bytes(n: Long) = if (n >= 1L shl 30) "%.1f ГБ".format(java.util.Locale.ROOT, n / 1073741824.0).replace('.', ',').replace(",0 ", " ") else "${(n shr 20).coerceAtLeast(1)} МБ"

/** Files with new names: the old path to the new one. The same file is known by its size. */
fun renamed(old: List<Pair<String, Long>>, now: List<Pair<String, Long>>): Map<String, String> {
    val fresh = (now - old.toSet()).groupBy({ it.second }, { it.first })
    return (old - now.toSet()).groupBy({ it.second }, { it.first }).flatMap { (size, was) -> fresh[size]?.takeIf { it.size == was.size }?.let { was.zip(it) }.orEmpty() }.toMap()
}

/** From the hour [from] till six in the morning. */
fun atNight(hour: Int, from: Int) = hour >= from || hour < 6

/** What to listen to after [b]: the next unread book of the same folder or, if there is none, of the same author. */
fun nextBook(b: Book, all: List<Book>): Book? {
    fun shelf(x: Book) = x.key.trimEnd('/').substringBeforeLast('/', "")
    val rest = all.filter { !it.hidden && !it.done && it.id != b.id }
    fun after(l: List<Book>) = l.sortedWith { x, y -> natural.compare(x.key, y.key) }.firstOrNull { natural.compare(it.key, b.key) > 0 }
    return shelf(b).takeIf { '/' in it }?.let { s -> after(rest.filter { shelf(it) == s }) } ?: if (b.author.isBlank()) null else after(rest.filter { it.author == b.author })
}

/** How long the rest of the book will really sound. */
fun left(b: Book, pos: Long, total: Long = b.total) = ((total - pos) / if (b.speed > 0) b.speed else Prefs.speed).toLong()

fun plural(n: Int, one: String, few: String, many: String) =
    "$n " + if (n % 100 in 11..14) many else when (n % 10) { 1 -> one; 2, 3, 4 -> few; else -> many }

/** 1.25: "1,25×". */
fun times(speed: Float) = (Math.round(speed * 100) / 100.0).toString().removeSuffix(".0").replace('.', ',') + "×"

/** How far to go back after a break of [away] ms, so that the thread is not lost. */
fun rewindAfter(away: Long, most: Int): Long = when {
    away < 10_000 -> 0L
    away < 5 * 60_000 -> 3L
    away < 60 * 60_000 -> 10L
    away < 24 * 3_600_000L -> 20L
    else -> 30L
}.coerceAtMost(most.toLong()) * 1000

private val shortWord = Regex("""(?<![\p{L}\d])(\p{L}{1,2}|для|без|над|под|при|про|или|как) (?=\S)""")
/** A short word goes to the next line together with the word it belongs to. */
fun glued(s: String) = s.replace(shortWord, "$1\u00A0")
