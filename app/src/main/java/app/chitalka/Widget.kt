// Widget.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.util.SizeF
import android.view.KeyEvent
import android.widget.RemoteViews

/** The last book on the home screen: cover, chapter, back, play, forward. */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = refresh()

    companion object {
        fun refresh() {
            val c = App.ctx
            val m = AppWidgetManager.getInstance(c); val me = ComponentName(c, PlayerWidget::class.java)
            if (m.getAppWidgetIds(me).isEmpty()) return
            val b = Play.book ?: Store.book(Prefs.last)
            // A low widget is one line; a higher one has a big cover, the bar and the buttons under the name.
            val v = RemoteViews(mapOf(SizeF(180f, 50f) to view(c, b, R.layout.widget), SizeF(310f, 140f) to view(c, b, R.layout.widget_tall)))
            runCatching { m.updateAppWidget(me, v) }.onFailure { Diag.w("Виджет не обновлён", it) }
        }

        private fun view(c: Context, b: Book?, layout: Int) = RemoteViews(c.packageName, layout).also { v ->
            val tall = layout == R.layout.widget_tall
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            v.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(c, 1, Intent(c, MainActivity::class.java).putExtra("player", b != null), flags))
            if (b == null) return@also
            v.setTextViewText(R.id.title, if (tall) glued(b.title) else b.title) // in a narrow line the glued words would be torn in the middle
            val pos = if (Play.book != null) Play.pos else b.pos
            v.setTextViewText(R.id.note, if (b.done) "Прочитана" else "Осталось ${words(left(b, pos))}")
            v.setImageViewBitmap(R.id.cover, Cover.get(b, if (tall) 480 else 240))
            if (tall) v.setProgressBar(R.id.bar, 1000, if (b.done) 1000 else if (b.total > 0) (pos * 1000 / b.total).toInt() else 0, false)
            v.setTextViewText(R.id.back_n, "${Prefs.back}"); v.setTextViewText(R.id.fwd_n, "${Prefs.forward}")
            v.setContentDescription(R.id.back, "Назад на ${Prefs.back} секунд"); v.setContentDescription(R.id.fwd, "Вперёд на ${Prefs.forward} секунд")
            // The card wears the colour of the book, as in the app.
            val t = Cover.findTint(b)
            v.setColorStateList(R.id.root, "setBackgroundTintList", ColorStateList.valueOf(t.at(.38f)))
            v.setColorStateList(R.id.play, "setImageTintList", ColorStateList.valueOf(t.at(.30f)))
            v.setImageViewResource(R.id.play, if (Play.playing) R.drawable.ic_pause else R.drawable.ic_play)
            val key = Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(ComponentName(c, PressReceiver::class.java))
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            v.setOnClickPendingIntent(R.id.play, PendingIntent.getBroadcast(c, 2, key, flags))
            listOf("back" to R.id.back, "fwd" to R.id.fwd).forEachIndexed { i, (a, id) ->
                v.setOnClickPendingIntent(id, PendingIntent.getBroadcast(c, 3 + i, Intent(c, SkipReceiver::class.java).setAction(a), flags))
            }
        }
    }
}
