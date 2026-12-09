package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import androidx.core.net.toUri
import com.example.MainActivity
import com.example.R
import com.example.daily.ZipDailyCalendar
import com.example.data.ZipWidgetBridge

class DailyZipWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        refreshAll(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    companion object {
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, DailyZipWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            for (appWidgetId in ids) {
                updateWidget(context, manager, appWidgetId)
            }
        }

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val today = ZipDailyCalendar.todayPacific()
            val todayKey = ZipDailyCalendar.dateKey(today)
            val snapshot = ZipWidgetBridge.loadSnapshot(context)
            val accent = ZipWidgetBridge.loadAccent(context)

            val puzzleNumber = ZipDailyCalendar.puzzleNumber(today)
            val boardSize = if (snapshot?.dateKey == todayKey) {
                snapshot.boardSize
            } else {
                ZipDailyCalendar.boardSize(today)
            }
            val difficulty = if (snapshot?.dateKey == todayKey) {
                snapshot.difficulty
            } else {
                ZipDailyCalendar.difficulty(today)
            }
            val completed = snapshot?.lastCompletionDateKey == todayKey
            val yesterdayKey = ZipDailyCalendar.previousDateKey(today)
            val streak = if (snapshot != null &&
                (snapshot.lastCompletionDateKey == todayKey ||
                    snapshot.lastCompletionDateKey == yesterdayKey)
            ) {
                snapshot.currentStreak
            } else {
                0
            }

            val views = RemoteViews(context.packageName, R.layout.widget_daily_zip)
            views.setTextViewText(R.id.widget_puzzle_title, "Puzzle #$puzzleNumber")
            views.setTextViewText(R.id.widget_puzzle_meta, "$boardSize × $boardSize · $difficulty")

            val accentColor = Color.rgb(
                (accent.red * 255).toInt(),
                (accent.green * 255).toInt(),
                (accent.blue * 255).toInt()
            )
            if (completed) {
                views.setTextViewText(R.id.widget_status_badge, "DONE")
                views.setTextColor(R.id.widget_status_badge, Color.rgb(74, 222, 128))
                views.setTextViewText(R.id.widget_streak_text, "Completed today · $streak-day streak")
                views.setTextColor(R.id.widget_streak_text, Color.rgb(74, 222, 128))
            } else {
                views.setTextViewText(R.id.widget_status_badge, "PLAY")
                views.setTextColor(R.id.widget_status_badge, accentColor)
                views.setTextViewText(R.id.widget_streak_text, "$streak-day streak · Tap to play")
                views.setTextColor(R.id.widget_streak_text, Color.rgb(255, 166, 48))
            }

            val tapIntent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = "zipline://daily".toUri()
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
