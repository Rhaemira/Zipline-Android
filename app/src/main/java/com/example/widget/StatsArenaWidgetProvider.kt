package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.graphics.Color
import android.widget.RemoteViews
import com.example.R
import com.example.viewmodel.ZipGameViewModel

class StatsArenaWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        DailyZipWidgetProvider.refreshAll(context)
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
        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val data = resolveWidgetData(context)
            val views = RemoteViews(context.packageName, R.layout.widget_stats_arena)
            views.setTextViewText(R.id.arena_daily_title, "Daily #${data.puzzleNumber}")
            views.setTextViewText(R.id.arena_daily_meta, "${data.boardSize} × ${data.boardSize} · ${data.difficulty}")
            views.setTextViewText(R.id.arena_streak_text, "${data.streak}-day streak")
            views.setTextViewText(R.id.arena_solved_value, data.solvedCount.toString())

            val bestLabel = data.bestTimeSeconds?.let { ZipGameViewModel.formatDuration(it) } ?: "--:--"
            views.setTextViewText(R.id.arena_best_value, bestLabel)

            if (data.completed) {
                views.setTextViewText(R.id.arena_status_badge, "DONE ✓")
                views.setTextColor(R.id.arena_status_badge, Color.rgb(134, 239, 172))
                views.setInt(R.id.arena_status_badge, "setBackgroundResource", R.drawable.widget_pill_done)
            } else {
                views.setTextViewText(R.id.arena_status_badge, "READY")
                views.setTextColor(R.id.arena_status_badge, Color.rgb(196, 181, 253))
                views.setInt(R.id.arena_status_badge, "setBackgroundResource", R.drawable.widget_pill_accent)
            }

            views.setOnClickPendingIntent(
                R.id.arena_daily_pane,
                createDeepLinkPendingIntent(context, appWidgetId + 3000, "zipline://daily")
            )
            views.setOnClickPendingIntent(
                R.id.arena_quick_play_cta,
                createDeepLinkPendingIntent(context, appWidgetId + 3500, "zipline://play")
            )
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
