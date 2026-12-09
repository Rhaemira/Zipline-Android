package com.example.data

import android.content.Context
import androidx.core.content.edit
import com.example.model.ZipDifficulty
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class ZipStatsState(
    val solvedCount: Int = 0,
    val bestTimes: Map<String, Double> = emptyMap()
)

data class ZipStatsOutcome(
    val isNewBest: Boolean,
    val best: Double?
)

class ZipStatsStore(context: Context) {
    private val prefs = context.getSharedPreferences("zip_stats", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<ZipStatsState> = _state.asStateFlow()

    private fun loadInitial(): ZipStatsState {
        val solved = prefs.getInt(KEY_SOLVED, 0)
        val rawBest = prefs.getString(KEY_BEST, null)
        val map = LinkedHashMap<String, Double>()
        if (rawBest != null) {
            try {
                val obj = JSONObject(rawBest)
                for (k in obj.keys()) {
                    map[k] = obj.getDouble(k)
                }
            } catch (_: Exception) {
            }
        }
        return ZipStatsState(solvedCount = solved, bestTimes = map)
    }

    fun bestTime(size: Int, difficulty: ZipDifficulty, hasWalls: Boolean): Double? =
        _state.value.bestTimes[key(size, difficulty, hasWalls)]

    fun recordCompletion(
        size: Int,
        difficulty: ZipDifficulty,
        hasWalls: Boolean,
        timeSeconds: Double,
        isEligibleForBest: Boolean
    ): ZipStatsOutcome {
        val newSolved = _state.value.solvedCount + 1
        val entryKey = key(size, difficulty, hasWalls)
        val currentMap = _state.value.bestTimes.toMutableMap()
        val previous = currentMap[entryKey]

        if (!isEligibleForBest) {
            prefs.edit { putInt(KEY_SOLVED, newSolved) }
            _state.value = _state.value.copy(solvedCount = newSolved)
            return ZipStatsOutcome(isNewBest = false, best = previous)
        }

        if (previous == null || timeSeconds < previous) {
            currentMap[entryKey] = timeSeconds
            persist(newSolved, currentMap)
            _state.value = ZipStatsState(solvedCount = newSolved, bestTimes = currentMap)
            return ZipStatsOutcome(isNewBest = true, best = timeSeconds)
        }

        prefs.edit { putInt(KEY_SOLVED, newSolved) }
        _state.value = _state.value.copy(solvedCount = newSolved)
        return ZipStatsOutcome(isNewBest = false, best = previous)
    }

    fun reset() {
        prefs.edit { remove(KEY_SOLVED).remove(KEY_BEST) }
        _state.value = ZipStatsState()
    }

    private fun persist(solved: Int, map: Map<String, Double>) {
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)
        prefs.edit {
            putInt(KEY_SOLVED, solved)
            putString(KEY_BEST, obj.toString())
        }
    }

    companion object {
        private const val KEY_SOLVED = "zip.stats.solved"
        private const val KEY_BEST = "zip.stats.best"

        fun key(size: Int, difficulty: ZipDifficulty, hasWalls: Boolean): String =
            "${size}x${size}|${difficulty.rawValue}|${if (hasWalls) "walls" else "open"}"
    }
}
