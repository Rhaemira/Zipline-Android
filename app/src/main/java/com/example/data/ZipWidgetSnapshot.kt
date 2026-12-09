package com.example.data

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import com.example.widget.DailyZipWidgetProvider
import org.json.JSONObject

data class ZipWidgetSnapshot(
    val dateKey: String,
    val puzzleNumber: Int,
    val boardSize: Int,
    val difficulty: String,
    val currentStreak: Int,
    val longestStreak: Int,
    val completionCount: Int,
    val lastCompletionDateKey: String?
) {
    val completedToday: Boolean
        get() = lastCompletionDateKey == dateKey

    fun toJson(): String = JSONObject().apply {
        put("dateKey", dateKey)
        put("puzzleNumber", puzzleNumber)
        put("boardSize", boardSize)
        put("difficulty", difficulty)
        put("currentStreak", currentStreak)
        put("longestStreak", longestStreak)
        put("completionCount", completionCount)
        if (lastCompletionDateKey != null) {
            put("lastCompletionDateKey", lastCompletionDateKey)
        }
    }.toString()

    companion object {
        fun fromJson(raw: String): ZipWidgetSnapshot? = try {
            val obj = JSONObject(raw)
            ZipWidgetSnapshot(
                dateKey = obj.getString("dateKey"),
                puzzleNumber = obj.getInt("puzzleNumber"),
                boardSize = obj.getInt("boardSize"),
                difficulty = obj.getString("difficulty"),
                currentStreak = obj.getInt("currentStreak"),
                longestStreak = obj.getInt("longestStreak"),
                completionCount = obj.getInt("completionCount"),
                lastCompletionDateKey = obj.optString("lastCompletionDateKey", "").ifEmpty { null }
            )
        } catch (_: Exception) {
            null
        }
    }
}

object ZipWidgetBridge {
    private const val PREFS_NAME = "zip_widget_bridge"
    private const val KEY_SNAPSHOT = "zip.widget.snapshot.v1"
    private const val KEY_ACCENT = "zip.widget.accent"

    fun publish(context: Context, snapshot: ZipWidgetSnapshot) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putString(KEY_SNAPSHOT, snapshot.toJson())
            }
        notifyWidgets(context)
    }

    fun publishAccent(context: Context, accent: ZipAccent) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putString(KEY_ACCENT, accent.rawValue)
            }
        notifyWidgets(context)
    }

    fun loadSnapshot(context: Context): ZipWidgetSnapshot? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SNAPSHOT, null) ?: return null
        return ZipWidgetSnapshot.fromJson(raw)
    }

    fun loadAccent(context: Context): ZipAccent {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACCENT, null)
        return ZipAccent.fromRawValue(raw)
    }

    private fun notifyWidgets(context: Context) {
        DailyZipWidgetProvider.refreshAll(context)
        val manager = AppWidgetManager.getInstance(context)
        val component = ComponentName(context, DailyZipWidgetProvider::class.java)
        val ids = manager.getAppWidgetIds(component)
        if (ids.isNotEmpty()) {
            val intent = Intent(context, DailyZipWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(intent)
        }
    }
}
