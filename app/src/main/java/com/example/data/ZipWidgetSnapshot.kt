package com.example.data

import android.content.Context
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

data class ZipWidgetStatsSummary(
    val solvedCount: Int = 0,
    val bestTimeSeconds: Double? = null
)

object ZipWidgetBridge {
    private const val PREFS_NAME = "zip_widget_bridge"
    private const val KEY_SNAPSHOT = "zip.widget.snapshot.v1"
    private const val KEY_ACCENT = "zip.widget.accent"
    private const val KEY_SOLVED_COUNT = "zip.widget.stats.solved"
    private const val KEY_BEST_TIME = "zip.widget.stats.best6x6"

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

    fun publishStats(context: Context, solvedCount: Int, bestTimeSeconds: Double?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putInt(KEY_SOLVED_COUNT, solvedCount)
                if (bestTimeSeconds != null) {
                    putFloat(KEY_BEST_TIME, bestTimeSeconds.toFloat())
                } else {
                    remove(KEY_BEST_TIME)
                }
            }
        notifyWidgets(context)
    }

    fun loadSnapshot(context: Context): ZipWidgetSnapshot? = try {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SNAPSHOT, null) ?: return null
        ZipWidgetSnapshot.fromJson(raw)
    } catch (_: Exception) {
        null
    }

    fun loadAccent(context: Context): ZipAccent = try {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACCENT, null)
        ZipAccent.fromRawValue(raw)
    } catch (_: Exception) {
        ZipAccent.VIOLET
    }

    fun loadStats(context: Context): ZipWidgetStatsSummary = try {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val solved = prefs.getInt(KEY_SOLVED_COUNT, 0)
        val best = if (prefs.contains(KEY_BEST_TIME)) {
            prefs.getFloat(KEY_BEST_TIME, 0f).toDouble()
        } else {
            null
        }
        ZipWidgetStatsSummary(solvedCount = solved, bestTimeSeconds = best)
    } catch (_: Exception) {
        ZipWidgetStatsSummary()
    }

    fun notifyWidgets(context: Context) {
        DailyZipWidgetProvider.refreshAll(context)
    }
}
