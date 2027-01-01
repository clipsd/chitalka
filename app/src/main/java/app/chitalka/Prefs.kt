// Prefs.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableIntStateOf
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

enum class ThemeMode(val title: String) { LIGHT("Светлая"), DARK("Тёмная"), SYSTEM("Как в телефоне") }
enum class Head(val title: String) { FORWARD("Вперёд"), BACK("Назад"), NEXT("Следующая глава"), PREV("Предыдущая глава"), MARK("Закладка") }
enum class Order(val title: String) { PLAYED("Недавно открытые"), ADDED("Недавно добавленные"), TITLE("По названию"), AUTHOR("По автору"), LENGTH("По длине") }

/** All settings. Compose screens re-read them when [version] changes. */
object Prefs {
    val sp: SharedPreferences by lazy { App.ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val version = mutableIntStateOf(0)

    // Playing
    var back by int("back", 10)
    var forward by int("forward", 30)
    /** What the gestures "next track" and "previous track" of the headphones do. */
    var headNext by enum("head_next", Head.FORWARD)
    var headPrev by enum("head_prev", Head.BACK)
    /** Go back a little after a break, seconds at most; 0: never. */
    var rewind by int("rewind", 30)
    private var speed100 by int("speed", 100)
    /** For books that do not have their own. */
    var speed: Float get() = speed100 / 100f; set(v) { speed100 = Math.round(v * 100) }
    var silence by bool("silence", false)

    // Sleep timer
    var timer by int("timer", 30)
    var fade by bool("fade", true)
    var shake by bool("shake", true)
    /** The timer starts by itself when a book is played late in the evening or at night. */
    var night by bool("night", false)
    var nightFrom by int("night_from", 22)
    var nightMin by int("night_min", 30)
    /** Switched off by hand tonight: until this moment, seconds. */
    var nightOff by int("night_off", 0)
    /** The timer during a pause: the phone may close the app before the book goes on. */
    var kept by string("kept", "")

    // Library
    private var rootList by string("roots", "Audiobooks/")
    var roots: List<String> get() = rootList.split('\n').filter { it.isNotEmpty() }; set(v) { rootList = v.distinct().joinToString("\n") }
    var order by enum("order", Order.PLAYED)
    var grid by bool("grid", true)
    /** The book that the button of the headphones starts. */
    var last by int("last", 0)

    /** The question about the saving of battery is asked by itself only once. */
    var askedPower by bool("asked_power", false)
    /** The same about the right to install new versions. */
    var askedUpdate by bool("asked_update", false)

    // New versions
    var autoUpdate by bool("auto_update", true)
    /** The newer version seen on GitHub, empty: none. */
    var newVersion by string("new_version", "")
    /** When GitHub was asked, ms. */
    private var lookedAt by string("looked", "0")
    var looked: Long get() = lookedAt.toLongOrNull() ?: 0; set(v) { lookedAt = "$v" }

    // Look
    var theme by enum("theme", ThemeMode.LIGHT)
    var black by bool("black", false)
    /** The player is painted in the colour of the cover. */
    var tinted by bool("tinted", true)
    /** Which books have a view of a country for a cover. */
    var cards by enum("cards", Cards.MISSING)
    var fontScale by int("font_scale", 100)

    private abstract class P<T>(val key: String) : ReadWriteProperty<Any?, T> {
        abstract fun read(): T
        abstract fun SharedPreferences.Editor.write(v: T)
        override fun getValue(thisRef: Any?, property: KProperty<*>): T { version.intValue; return read() }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            sp.edit().apply { write(value) }.apply()
            version.intValue++
        }
    }
    private fun bool(key: String, def: Boolean): ReadWriteProperty<Any?, Boolean> = object : P<Boolean>(key) {
        override fun read() = sp.getBoolean(key, def)
        override fun SharedPreferences.Editor.write(v: Boolean) { putBoolean(key, v) }
    }
    private fun int(key: String, def: Int): ReadWriteProperty<Any?, Int> = object : P<Int>(key) {
        override fun read() = sp.getInt(key, def)
        override fun SharedPreferences.Editor.write(v: Int) { putInt(key, v) }
    }
    private fun string(key: String, def: String): ReadWriteProperty<Any?, String> = object : P<String>(key) {
        override fun read() = sp.getString(key, def) ?: def
        override fun SharedPreferences.Editor.write(v: String) { putString(key, v) }
    }
    private inline fun <reified E : Enum<E>> enum(key: String, def: E): ReadWriteProperty<Any?, E> = object : P<E>(key) {
        override fun read() = enumValues<E>().firstOrNull { it.name == sp.getString(key, null) } ?: def
        override fun SharedPreferences.Editor.write(v: E) { putString(key, v.name) }
    }
}
