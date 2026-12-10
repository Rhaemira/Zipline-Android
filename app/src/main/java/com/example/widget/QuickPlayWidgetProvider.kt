package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.example.R

class QuickPlayWidgetProvider : AppWidgetProvider() {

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
            val views = RemoteViews(context.packageName, R.layout.widget_quick_play)
            views.setTextViewText(R.id.streak_widget_count, data.streak.toString())
            views.setTextViewText(
                R.id.streak_widget_meta,
                "#${data.puzzleNumber} · ${data.boardSize}×${data.boardSize} ${data.difficulty}"
            )
            if (data.completed) {
                views.setTextViewText(R.id.streak_widget_cta, "Quick Play ▸")
                views.setOnClickPendingIntent(
                    R.id.streak_widget_root,
                    createDeepLinkPendingIntent(context, appWidgetId + 2000, "zipline://play")
                )
            } else {
                views.setTextViewText(R.id.streak_widget_cta, "Play Daily ▸")
                views.setOnClickPendingIntent(
                    R.id.streak_widget_root,
                    createDeepLinkPendingIntent(context, appWidgetId + 2000, "zipline://daily")
                )
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
