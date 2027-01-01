// Store.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

/** [pos]: the place in the whole book, ms. [speed] 0: the common one. [boost]: louder by so many dB. */
data class Book(
    val id: Int, val key: String, val title: String, val author: String, val count: Int, val total: Long, val pos: Long,
    val played: Long, val added: Long, val done: Boolean, val hidden: Boolean, val speed: Float, val boost: Int, val silence: Boolean?, val tone: Voice,
) {
    val started get() = !done && pos > 0
    val share get() = if (done) 1f else if (total > 0) (pos.toFloat() / total).coerceIn(0f, 1f) else 0f
}
/** [start]: where the file begins in the whole book. */
class Track(val path: String, val uri: String, val name: String, val ms: Long, val start: Long)
class Chapter(val title: String, val start: Long, val end: Long)
class Mark(val id: Int, val pos: Long, val note: String, val made: Long)
/** How the voice sounds: for muffled recordings and for sharp ones. */
enum class Voice(val title: String) { PLAIN("Как в записи"), CLEAR("Чётче"), SOFT("Мягче") }
/** Where the listener has been: written by itself, to find the place after an accidental jump or after falling asleep. */
class Past(val pos: Long, val why: Why, val at: Long)
enum class Why(val text: String) { GOING("Книга играла"), PAUSE("Пауза"), JUMP("Отсюда был переход"), TIMER("Включён таймер сна"), SLEEP("Книгу остановил таймер сна") }

/** Books, places, bookmarks, days. A book whose files are gone keeps its place and comes back with it. */
object Store : SQLiteOpenHelper(App.ctx, "books.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) { db.enableWriteAheadLogging() }
    override fun onCreate(db: SQLiteDatabase) = listOf(
        """CREATE TABLE books(id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT UNIQUE, title TEXT, author TEXT, edited INTEGER DEFAULT 0,
            count INTEGER, total INTEGER, at_path TEXT, at_ms INTEGER DEFAULT 0, pos INTEGER DEFAULT 0, played INTEGER DEFAULT 0, added INTEGER,
            done INTEGER DEFAULT 0, hidden INTEGER DEFAULT 0, gone INTEGER DEFAULT 0, speed REAL DEFAULT 0, boost INTEGER DEFAULT 0, silence INTEGER, tone INTEGER DEFAULT 0)""",
        "CREATE TABLE tracks(book INTEGER, n INTEGER, path TEXT, uri TEXT, name TEXT, ms INTEGER, size INTEGER, PRIMARY KEY(book, n))",
        "CREATE TABLE probed(path TEXT PRIMARY KEY, size INTEGER, ms INTEGER)",
        "CREATE TABLE inner_chapters(path TEXT, start INTEGER, title TEXT)",
        "CREATE INDEX inner_path ON inner_chapters(path)",
        "CREATE TABLE marks(id INTEGER PRIMARY KEY AUTOINCREMENT, book INTEGER, path TEXT, ms INTEGER, note TEXT, made INTEGER)",
        "CREATE TABLE past(id INTEGER PRIMARY KEY AUTOINCREMENT, book INTEGER, path TEXT, ms INTEGER, why TEXT, at INTEGER)",
        "CREATE TABLE days(day TEXT PRIMARY KEY, sec INTEGER)",
    ).forEach(db::execSQL)
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}

    private fun <T> all(sql: String, vararg a: Any, row: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, a.map { it.toString() }.toTypedArray()).use { c -> buildList { while (c.moveToNext()) add(row(c)) } }

    private fun book(c: Cursor) = Book(
        c.getInt(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4), c.getLong(5), c.getLong(6), c.getLong(7), c.getLong(8),
        c.getInt(9) == 1, c.getInt(10) == 1, c.getFloat(11), c.getInt(12), if (c.isNull(13)) null else c.getInt(13) == 1,
        Voice.entries.getOrElse(c.getInt(14)) { Voice.PLAIN },
    )
    private const val COLS = "id, key, title, author, count, total, pos, played, added, done, hidden, speed, boost, silence, tone"
    fun books() = all("SELECT $COLS FROM books WHERE gone = 0", row = ::book)
    fun book(id: Int) = all("SELECT $COLS FROM books WHERE id = ?", id, row = ::book).firstOrNull()

    fun tracks(book: Int): List<Track> {
        var at = 0L
        return all("SELECT path, uri, name, ms FROM tracks WHERE book = ? ORDER BY n", book) { c -> Track(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), at).also { at += it.ms } }
    }

    /** A file is a chapter, unless it has chapters inside. */
    fun chapters(tracks: List<Track>): List<Chapter> {
        val inner = all("SELECT path, start, title FROM inner_chapters WHERE path IN (SELECT path FROM tracks WHERE book IN (SELECT book FROM tracks WHERE path = ?)) ORDER BY start", tracks.firstOrNull()?.path ?: return emptyList()) {
            it.getString(0) to (it.getLong(1) to it.getString(2)) }.groupBy({ it.first }, { it.second })
        return tracks.flatMap { t -> parts(t, inner[t.path].orEmpty().filter { it.first < t.ms }) }
    }
    private fun parts(t: Track, inside: List<Pair<Long, String>>): List<Chapter> =
        if (inside.size < 2) listOf(Chapter(t.name, t.start, t.start + t.ms))
        else inside.mapIndexed { i, (s, name) -> Chapter(name.ifBlank { "Глава ${i + 1}" }, t.start + if (i == 0) 0 else s, t.start + (inside.getOrNull(i + 1)?.first ?: t.ms)) }

    fun place(tracks: List<Track>, path: String?, ms: Long): Long? = tracks.firstOrNull { it.path == path }?.let { it.start + if (it.ms > 0) ms.coerceIn(0, it.ms) else ms.coerceAtLeast(0) }
    /** The file and the place in it, exactly as saved. */
    fun saved(book: Int) = all("SELECT at_path, at_ms FROM books WHERE id = ?", book) { it.getString(0) to it.getLong(1) }.firstOrNull()

    /** What has been found on the phone now. Places, own names and settings of the books stay. */
    @Synchronized
    fun sync(found: List<Group>) {
        val db = writableDatabase
        val keys = found.map { it.key }.toSet()
        // One book at a time: saving the place of the playing book must not wait for the whole library.
        found.forEach { g ->
            val lengths = g.files.map { f -> all("SELECT ms FROM probed WHERE path = ? AND size = ? AND ms > 0", f.path, f.size) { it.getLong(0) }.firstOrNull() ?: f.ms }
            val names = chapterNames(g.files)
            val now = g.files.mapIndexed { i, f -> listOf(f.path, f.uri, names[i], lengths[i], f.size) }
            moved(g, keys)
            val old = all("SELECT id, gone, title, author, edited FROM books WHERE key = ?", g.key) { listOf(it.getInt(0), it.getInt(1), it.getString(2), it.getString(3), it.getInt(4)) }.firstOrNull()
            val known = old?.let { o -> all("SELECT path, uri, name, ms, size FROM tracks WHERE book = ? ORDER BY n", o[0]) { listOf(it.getString(0), it.getString(1), it.getString(2), it.getLong(3), it.getLong(4)) } }
            if (old != null && known == now && old[1] == 0 && (old[4] == 1 || old[2] == g.title && old[3] == g.author)) return@forEach
            db.beginTransactionNonExclusive()
            try {
                db.execSQL("INSERT OR IGNORE INTO books(key, title, author, added) VALUES(?, ?, ?, ?)", arrayOf<Any?>(g.key, g.title, g.author, System.currentTimeMillis()))
                val id = all("SELECT id FROM books WHERE key = ?", g.key) { it.getInt(0) }.first()
                db.execSQL("UPDATE books SET gone = 0 WHERE id = ?", arrayOf<Any?>(id))
                db.execSQL("UPDATE books SET title = ?, author = ? WHERE id = ? AND edited = 0", arrayOf<Any?>(g.title, g.author, id))
                db.execSQL("DELETE FROM tracks WHERE book = ?", arrayOf<Any?>(id))
                g.files.forEachIndexed { i, f -> db.execSQL("INSERT INTO tracks VALUES(?, ?, ?, ?, ?, ?, ?)", arrayOf<Any?>(id, i, f.path, f.uri, names[i], lengths[i], f.size)) }
                rename(id, renamed(known.orEmpty().map { it[0] as String to it[4] as Long }, g.files.map { it.path to it.size }))
                val t = tracks(id)
                db.execSQL("UPDATE books SET count = ?, total = ? WHERE id = ?", arrayOf<Any?>(t.size, t.sumOf { it.ms }, id))
                val (p, ms, was) = all("SELECT at_path, at_ms, pos FROM books WHERE id = ? AND done = 0", id) { Triple(it.getString(0), it.getLong(1), it.getLong(2)) }.firstOrNull() ?: Triple(null, 0L, 0L)
                // The files were cut anew or replaced by others: at least about the same place, never the beginning.
                db.execSQL("UPDATE books SET pos = ? WHERE id = ?", arrayOf<Any?>(place(t, p, ms) ?: was.coerceAtMost(t.sumOf { it.ms }), id))
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        all("SELECT id, key FROM books WHERE gone = 0") { it.getInt(0) to it.getString(1) }.filter { it.second !in keys }.forEach { db.execSQL("UPDATE books SET gone = 1 WHERE id = ?", arrayOf<Any?>(it.first)) }
    }

    /** A new folder with the same files as in a book that is not found any more: this is that book, renamed or moved. */
    private fun moved(g: Group, keys: Set<String>) {
        if (all("SELECT 1 FROM books WHERE key = ?", g.key) { 1 }.isNotEmpty()) return
        val sizes = g.files.map { it.size }.sorted()
        val id = all("SELECT id, key FROM books WHERE count = ? ORDER BY played DESC", g.files.size) { it.getInt(0) to it.getString(1) }
            .firstOrNull { (id, key) -> key !in keys && all("SELECT size FROM tracks WHERE book = ? ORDER BY size", id) { it.getLong(0) } == sizes }?.first ?: return
        writableDatabase.execSQL("UPDATE books SET key = ? WHERE id = ?", arrayOf<Any?>(g.key, id))
    }
    /** The place, the bookmarks and the history follow the files. In one step: "1" may have become "2", and "2" "3". */
    private fun rename(book: Int, to: Map<String, String>) {
        if (to.isEmpty()) return
        val marks = to.keys.joinToString { "?" }; val cases = to.keys.joinToString(" ") { "WHEN ? THEN ?" }
        val args = (to.flatMap { listOf(it.key, it.value) } + book + to.keys).toTypedArray<Any?>()
        writableDatabase.execSQL("UPDATE books SET at_path = CASE at_path $cases END WHERE id = ? AND at_path IN ($marks)", args)
        for (t in listOf("marks", "past")) writableDatabase.execSQL("UPDATE $t SET path = CASE path $cases END WHERE book = ? AND path IN ($marks)", args)
    }

    /** Is there something to play when a button is pressed outside the app. */
    fun playable(id: Int) = all("SELECT 1 FROM books WHERE id = ? AND gone = 0 AND count > 0", id) { 1 }.isNotEmpty()

    fun unprobed(files: List<Found>) = files.filter { f -> all("SELECT 1 FROM probed WHERE path = ? AND size = ?", f.path, f.size) { 1 }.isEmpty() }
    @Synchronized
    fun probed(f: Found, ms: Long, chapters: List<Pair<Long, String>>) {
        val db = writableDatabase
        db.execSQL("DELETE FROM inner_chapters WHERE path = ?", arrayOf<Any?>(f.path))
        chapters.forEach { db.execSQL("INSERT INTO inner_chapters VALUES(?, ?, ?)", arrayOf<Any?>(f.path, it.first, it.second)) }
        // The player may have learned the length meanwhile: zero does not replace it.
        db.execSQL("INSERT OR REPLACE INTO probed VALUES(?1, ?2, MAX(?3, IFNULL((SELECT ms FROM probed WHERE path = ?1 AND size = ?2), 0)))", arrayOf<Any?>(f.path, f.size, ms))
    }

    /** False: already known. */
    fun learned(path: String, ms: Long): Boolean {
        if (all("SELECT 1 FROM probed p JOIN tracks t ON t.path = p.path AND t.size = p.size WHERE p.path = ? AND p.ms > 0", path) { 1 }.isNotEmpty()) return false
        writableDatabase.execSQL("INSERT OR REPLACE INTO probed SELECT path, size, ? FROM tracks WHERE path = ? LIMIT 1", arrayOf<Any?>(ms, path))
        return true
    }

    fun savePlace(book: Int, t: Track, ms: Long) = writableDatabase.execSQL(
        "UPDATE books SET at_path = ?, at_ms = ?, pos = ?, played = ?, done = 0 WHERE id = ?", arrayOf<Any?>(t.path, ms, t.start + ms, System.currentTimeMillis(), book))
    fun setDone(book: Int, done: Boolean) = writableDatabase.execSQL("UPDATE books SET done = ?, at_path = NULL, at_ms = 0, pos = 0 WHERE id = ?", arrayOf<Any?>(if (done) 1 else 0, book))
    fun rename(book: Int, title: String, author: String) = writableDatabase.execSQL("UPDATE books SET title = ?, author = ?, edited = 1 WHERE id = ?", arrayOf<Any?>(title, author, book))
    fun hide(book: Int, on: Boolean) = writableDatabase.execSQL("UPDATE books SET hidden = ? WHERE id = ?", arrayOf<Any?>(if (on) 1 else 0, book))
    fun sound(book: Int, speed: Float, boost: Int, silence: Boolean?, tone: Voice) {
        writableDatabase.update("books", ContentValues().apply { put("speed", speed); put("boost", boost); put("tone", tone.ordinal); if (silence == null) putNull("silence") else put("silence", if (silence) 1 else 0) }, "id = ?", arrayOf("$book"))
    }

    fun marks(book: Int, tracks: List<Track>) = all("SELECT id, path, ms, note, made FROM marks WHERE book = ?", book) { c ->
        place(tracks, c.getString(1), c.getLong(2))?.let { Mark(c.getInt(0), it, c.getString(3), c.getLong(4)) }
    }.filterNotNull().sortedBy { it.pos }
    fun addMark(book: Int, t: Track, ms: Long, note: String) = writableDatabase.execSQL("INSERT INTO marks(book, path, ms, note, made) VALUES(?, ?, ?, ?, ?)", arrayOf<Any?>(book, t.path, ms, note, System.currentTimeMillis()))
    fun noteMark(id: Int, note: String) = writableDatabase.execSQL("UPDATE marks SET note = ? WHERE id = ?", arrayOf<Any?>(note, id))
    fun dropMark(id: Int) = writableDatabase.execSQL("DELETE FROM marks WHERE id = ?", arrayOf<Any?>(id))

    /** Two notes of one kind about nearly the same place are one note. */
    fun past(book: Int, t: Track, ms: Long, why: Why) {
        val db = writableDatabase; val now = System.currentTimeMillis()
        val last = all("SELECT id, path, ms, why FROM past WHERE book = ? ORDER BY id DESC LIMIT 1", book) { c -> c.getInt(0).takeIf { c.getString(1) == t.path && c.getString(3) == why.name && kotlin.math.abs(c.getLong(2) - ms) < 60_000 } }.firstOrNull()
        if (last != null) { db.execSQL("UPDATE past SET ms = ?, at = ? WHERE id = ?", arrayOf<Any?>(ms, now, last)); return }
        db.execSQL("INSERT INTO past(book, path, ms, why, at) VALUES(?, ?, ?, ?, ?)", arrayOf<Any?>(book, t.path, ms, why.name, now))
        db.execSQL("DELETE FROM past WHERE book = ? AND id NOT IN (SELECT id FROM past WHERE book = ? ORDER BY id DESC LIMIT 200)", arrayOf<Any?>(book, book))
    }
    /** The latest first. */
    fun past(book: Int, tracks: List<Track>) = all("SELECT path, ms, why, at FROM past WHERE book = ? ORDER BY id DESC", book) { c ->
        place(tracks, c.getString(0), c.getLong(1))?.let { Past(it, Why.valueOf(c.getString(2)), c.getLong(3)) }
    }.filterNotNull()
    fun size(book: Int) = all("SELECT SUM(size) FROM tracks WHERE book = ?", book) { it.getLong(0) }.first()

    fun listened(sec: Int) = writableDatabase.execSQL("INSERT INTO days VALUES(?, ?) ON CONFLICT(day) DO UPDATE SET sec = sec + excluded.sec", arrayOf<Any?>(LocalDate.now().toString(), sec))
    fun days(): Map<LocalDate, Int> = all("SELECT day, sec FROM days") { LocalDate.parse(it.getString(0)) to it.getInt(1) }.toMap()
}
