// Power.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/** The saving of battery: phones, Samsung above all, put to sleep the apps that work long with the screen off. */
object Power {
    /** The phone leaves the app alone. */
    fun free(c: Context) = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

    /** The question of Android itself: one press on "allow", nothing to look for in the settings. */
    @SuppressLint("BatteryLife") // a book is played for hours with the screen off: this is what the question is for
    fun ask(c: Context) {
        val me = Uri.parse("package:${c.packageName}")
        for (i in listOf(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, me), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me)))
            if (runCatching { c.startActivity(i) }.onFailure { Diag.w("Запрос об энергосбережении не открылся", it) }.isSuccess) return
    }

    /** Already allowed: the page of the app, where it can be taken back. */
    fun settings(c: Context) { runCatching { c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))) } }
}
