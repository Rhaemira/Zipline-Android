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

internal data class ResolvedWidgetData(
    val puzzleNumber: Int,
    val boardSize: Int,
    val difficulty: String,
    val completed: Boolean,
    val streak: Int,
    val accentColor: Int,
    val solvedCount: Int,
    val bestTimeSeconds: Double?
)

internal fun resolveWidgetData(context: Context): ResolvedWidgetData {
    val today = ZipDailyCalendar.todayPacific()
    val todayKey = ZipDailyCalendar.dateKey(today)
    val snapshot = ZipWidgetBridge.loadSnapshot(context)
    val accent = ZipWidgetBridge.loadAccent(context)
    val stats = ZipWidgetBridge.loadStats(context)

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
    val accentColor = Color.rgb(
        (accent.red * 255).toInt(),
        (accent.green * 255).toInt(),
        (accent.blue * 255).toInt()
    )
    return ResolvedWidgetData(
        puzzleNumber = puzzleNumber,
        boardSize = boardSize,
        difficulty = difficulty,
        completed = completed,
        streak = streak,
        accentColor = accentColor,
        solvedCount = maxOf(stats.solvedCount, snapshot?.completionCount ?: 0),
        bestTimeSeconds = stats.bestTimeSeconds
    )
}

internal fun createDeepLinkPendingIntent(
    context: Context,
    requestCode: Int,
    deepLinkUri: String
): PendingIntent {
    val tapIntent = Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_VIEW
        data = deepLinkUri.toUri()
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    return PendingIntent.getActivity(
        context,
        requestCode,
        tapIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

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
            try {
                val manager = AppWidgetManager.getInstance(context) ?: return

                val dailyIds = manager.getAppWidgetIds(ComponentName(context, DailyZipWidgetProvider::class.java))
                for (appWidgetId in dailyIds) {
                    updateWidget(context, manager, appWidgetId)
                }

                val streakIds = manager.getAppWidgetIds(ComponentName(context, QuickPlayWidgetProvider::class.java))
                for (appWidgetId in streakIds) {
                    QuickPlayWidgetProvider.updateWidget(context, manager, appWidgetId)
                }

                val arenaIds = manager.getAppWidgetIds(ComponentName(context, StatsArenaWidgetProvider::class.java))
                for (appWidgetId in arenaIds) {
                    StatsArenaWidgetProvider.updateWidget(context, manager, appWidgetId)
                }
            } catch (_: Exception) {
            }
        }

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val data = resolveWidgetData(context)
            val views = RemoteViews(context.packageName, R.layout.widget_daily_zip)
            views.setTextViewText(R.id.widget_puzzle_title, "Puzzle #${data.puzzleNumber}")
            views.setTextViewText(R.id.widget_puzzle_meta, "${data.boardSize} × ${data.boardSize} · ${data.difficulty}")

            if (data.completed) {
                views.setTextViewText(R.id.widget_status_badge, "DONE ✓")
                views.setTextColor(R.id.widget_status_badge, Color.rgb(134, 239, 172))
                views.setInt(R.id.widget_status_badge, "setBackgroundResource", R.drawable.widget_pill_done)
                views.setTextViewText(R.id.widget_streak_text, "Solved · ${data.streak}-day streak")
                views.setTextColor(R.id.widget_streak_text, Color.rgb(134, 239, 172))
                views.setInt(R.id.widget_streak_pill, "setBackgroundResource", R.drawable.widget_pill_done)
            } else {
                views.setTextViewText(R.id.widget_status_badge, "READY")
                views.setTextColor(R.id.widget_status_badge, Color.rgb(196, 181, 253))
                views.setInt(R.id.widget_status_badge, "setBackgroundResource", R.drawable.widget_pill_accent)
                views.setTextViewText(R.id.widget_streak_text, "${data.streak}-day streak · Tap to play")
                views.setTextColor(R.id.widget_streak_text, Color.rgb(255, 184, 77))
                views.setInt(R.id.widget_streak_pill, "setBackgroundResource", R.drawable.widget_pill_amber)
            }

            views.setOnClickPendingIntent(
                R.id.widget_root,
                createDeepLinkPendingIntent(context, appWidgetId + 1000, "zipline://daily")
            )
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
