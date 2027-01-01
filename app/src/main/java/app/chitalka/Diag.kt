// Diag.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/**
 * The app's own diagnostic log. Holds times, book numbers and errors, never names of books:
 * it is meant to be handed over when something has to be found out.
 */
object Diag {
    private const val TAG = "Chitalka"
    private const val MAX = 400_000L
    private val stamp = DateTimeFormatter.ofPattern("dd.MM HH:mm:ss.SSS")
    private val io = Executors.newSingleThreadExecutor()
    // The external folder of the app: closed to other apps, but readable over USB without unlocking anything.
    private val dir: File by lazy { App.ctx.getExternalFilesDir(null) ?: App.ctx.filesDir }
    private val file get() = File(dir, "log.txt")
    private val older get() = File(dir, "log-old.txt")

    fun i(m: String) { Log.i(TAG, m); put(line('И', m, null)) }
    fun w(m: String, e: Throwable? = null) { Log.w(TAG, m, e); put(line('В', m, e)) }
    fun e(m: String, e: Throwable? = null) { Log.e(TAG, m, e); put(line('О', m, e)) }

    private fun line(level: Char, m: String, e: Throwable?) =
        "${stamp.format(LocalDateTime.now())} $level $m" + (e?.let { "\n" + Log.getStackTraceString(it).trimEnd().ifEmpty { "$it" } } ?: "") + "\n"

    private fun put(s: String) = io.execute { append(s) }

    @Synchronized
    private fun append(s: String) {
        runCatching {
            if (file.length() > MAX) { older.delete(); file.renameTo(older) }
            file.appendText(s)
        }
    }

    fun start(c: Context) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            append(line('О', "Программа упала, поток ${t.name}", e))
            before?.uncaughtException(t, e)
        }
        i("Запуск ${BuildConfig.VERSION_NAME}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
        io.execute { runCatching { exits(c) } }
    }

    /** Why Android ended the previous runs: the only trace of a kill, a freeze or a native crash. */
    private fun exits(c: Context) {
        val sp = c.getSharedPreferences("diag", Context.MODE_PRIVATE)
        val seen = sp.getLong("exit", 0)
        val list = c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 10).filter { it.timestamp > seen }
        list.sortedBy { it.timestamp }.forEach { x ->
            val why = when (x.reason) {
                ApplicationExitInfo.REASON_CRASH -> "ошибка в программе"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "ошибка в системной части"
                ApplicationExitInfo.REASON_ANR -> "программа не отвечала"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "телефону не хватило памяти"
                ApplicationExitInfo.REASON_USER_REQUESTED -> "закрыто пользователем или обновлением"
                ApplicationExitInfo.REASON_USER_STOPPED -> "остановлено вместе с профилем"
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "много тратила батареи"
                ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "изменились разрешения"
                ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "обновление"
                else -> "причина ${x.reason}"
            }
            val bad = x.reason in setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR)
            append(line(if (bad) 'О' else 'И', "Прошлый раз программа закрылась ${stamp.format(java.time.Instant.ofEpochMilli(x.timestamp).atZone(java.time.ZoneId.systemDefault()))}: $why. ${x.description.orEmpty()}", null))
        }
        list.maxOfOrNull { it.timestamp }?.let { sp.edit().putLong("exit", it).apply() }
    }
}
