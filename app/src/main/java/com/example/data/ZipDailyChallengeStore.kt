package com.example.data

import android.content.Context
import androidx.core.content.edit
import com.example.daily.ZipDailyCalendar
import com.example.daily.ZipDailyChallenge
import com.example.daily.ZipDailyPuzzleFactory
import com.example.daily.ZipDailyPuzzleSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate

data class ZipDailyRecord(
    val dateKey: String,
    val completedAtEpochMillis: Long,
    val elapsedSeconds: Double,
    val hintsUsed: Int,
    val usedSolution: Boolean
) {
    val isAssisted: Boolean
        get() = hintsUsed > 0 || usedSolution

    val isStreakEligible: Boolean
        get() = ZipDailyCalendar.dateKey(Instant.ofEpochMilli(completedAtEpochMillis)) == dateKey

    fun toJson(): JSONObject = JSONObject().apply {
        put("dateKey", dateKey)
        put("completedAtEpochMillis", completedAtEpochMillis)
        put("elapsedSeconds", elapsedSeconds)
        put("hintsUsed", hintsUsed)
        put("usedSolution", usedSolution)
    }

    companion object {
        fun fromJson(obj: JSONObject): ZipDailyRecord? = try {
            ZipDailyRecord(
                dateKey = obj.getString("dateKey"),
                completedAtEpochMillis = obj.getLong("completedAtEpochMillis"),
                elapsedSeconds = obj.getDouble("elapsedSeconds"),
                hintsUsed = obj.getInt("hintsUsed"),
                usedSolution = obj.getBoolean("usedSolution")
            )
        } catch (_: Exception) {
            null
        }
    }
}

data class ZipDailyChallengeState(
    val today: ZipDailyChallenge? = null,
    val isLoading: Boolean = false,
    val records: List<ZipDailyRecord> = emptyList()
) {
    val currentDateKey: String
        get() = ZipDailyCalendar.dateKey()

    val completedToday: Boolean
        get() = records.any { it.dateKey == currentDateKey && it.isStreakEligible }

    private val streakEligibleDateKeys: Set<String>
        get() = records.filter { it.isStreakEligible }.map { it.dateKey }.toSet()

    val currentStreak: Int
        get() = ZipDailyCalendar.currentStreak(streakEligibleDateKeys)

    val longestStreak: Int
        get() = ZipDailyCalendar.longestStreak(streakEligibleDateKeys)

    val completionCount: Int
        get() = records.size

    val cleanCompletionCount: Int
        get() = records.count { !it.isAssisted }

    val assistedCompletionCount: Int
        get() = records.count { it.isAssisted }

    val nextStreakMilestone: Int?
        get() = listOf(1, 3, 7, 14, 30, 60, 100).firstOrNull { it > currentStreak }

    fun recordFor(dateKey: String): ZipDailyRecord? =
        records.firstOrNull { it.dateKey == dateKey }
}

class ZipDailyChallengeStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("zip_daily_challenges", Context.MODE_PRIVATE)
    private val cacheMutex = Mutex()
    private val puzzleCache = LinkedHashMap<String, ZipDailyPuzzleSnapshot>()

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<ZipDailyChallengeState> = _state.asStateFlow()

    private fun loadInitialState(): ZipDailyChallengeState {
        val loadedRecords = ArrayList<ZipDailyRecord>()
        prefs.getString(KEY_RECORDS, null)?.let { raw ->
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    ZipDailyRecord.fromJson(arr.getJSONObject(i))?.let { loadedRecords.add(it) }
                }
            } catch (_: Exception) {
            }
        }
        prefs.getString(KEY_PUZZLE_CACHE, null)?.let { raw ->
            try {
                val obj = JSONObject(raw)
                for (k in obj.keys()) {
                    ZipDailyPuzzleSnapshot.fromJson(obj.getJSONObject(k))?.let {
                        puzzleCache[k] = it
                    }
                }
            } catch (_: Exception) {
            }
        }
        return ZipDailyChallengeState(
            records = loadedRecords.sortedByDescending { it.dateKey }
        )
    }

    suspend fun loadToday() {
        val key = ZipDailyCalendar.dateKey()
        val currentToday = _state.value.today
        if (currentToday?.dateKey == key) {
            publishWidgetSnapshot()
            return
        }

        _state.value = _state.value.copy(isLoading = true)
        val cached = cacheMutex.withLock { puzzleCache[key] }
        if (cached != null) {
            val date = ZipDailyCalendar.dateFromKey(key) ?: ZipDailyCalendar.todayPacific()
            _state.value = _state.value.copy(
                today = ZipDailyChallenge(key, date, cached.toPuzzle()),
                isLoading = false
            )
            publishWidgetSnapshot()
            return
        }

        val date = ZipDailyCalendar.dateFromKey(key) ?: ZipDailyCalendar.todayPacific()
        val challenge = withContext(Dispatchers.Default) {
            ZipDailyPuzzleFactory.makeChallenge(date)
        }

        if (ZipDailyCalendar.dateKey() != key) {
            loadToday()
            return
        }

        cacheChallenge(challenge)
        _state.value = _state.value.copy(
            today = challenge,
            isLoading = false
        )
        publishWidgetSnapshot()
    }

    suspend fun challengeFor(date: LocalDate): ZipDailyChallenge {
        val key = ZipDailyCalendar.dateKey(date)
        val cached = cacheMutex.withLock { puzzleCache[key] }
        if (cached != null) {
            return ZipDailyChallenge(key, date, cached.toPuzzle())
        }
        val challenge = withContext(Dispatchers.Default) {
            ZipDailyPuzzleFactory.makeChallenge(date)
        }
        cacheChallenge(challenge)
        return challenge
    }

    fun recordCompletion(
        dateKey: String,
        elapsedSeconds: Double,
        hintsUsed: Int,
        usedSolution: Boolean
    ) {
        val record = ZipDailyRecord(
            dateKey = dateKey,
            completedAtEpochMillis = System.currentTimeMillis(),
            elapsedSeconds = elapsedSeconds,
            hintsUsed = hintsUsed,
            usedSolution = usedSolution
        )

        val currentRecords = _state.value.records.toMutableList()
        val index = currentRecords.indexOfFirst { it.dateKey == dateKey }
        if (index >= 0) {
            val previous = currentRecords[index]
            val upgradesStreakEligibility = record.isStreakEligible && !previous.isStreakEligible
            val improvesSameClass = record.isStreakEligible == previous.isStreakEligible && (
                (previous.isAssisted && !record.isAssisted) ||
                    (previous.isAssisted == record.isAssisted && record.elapsedSeconds < previous.elapsedSeconds)
                )
            if (!upgradesStreakEligibility && !improvesSameClass) return
            currentRecords[index] = record
        } else {
            currentRecords.add(record)
        }

        val sorted = currentRecords.sortedByDescending { it.dateKey }
        persistRecords(sorted)
        _state.value = _state.value.copy(records = sorted)
        publishWidgetSnapshot()
    }

    private suspend fun cacheChallenge(challenge: ZipDailyChallenge) {
        val json = cacheMutex.withLock {
            puzzleCache[challenge.dateKey] = ZipDailyPuzzleSnapshot.fromPuzzle(challenge.puzzle)
            if (puzzleCache.size > 30) {
                val retained = puzzleCache.keys.sortedDescending().take(30).toSet()
                puzzleCache.keys.retainAll(retained)
            }
            JSONObject().apply {
                for ((k, v) in puzzleCache) {
                    put(k, v.toJson())
                }
            }.toString()
        }
        prefs.edit { putString(KEY_PUZZLE_CACHE, json) }
    }

    private fun persistRecords(records: List<ZipDailyRecord>) {
        val arr = JSONArray()
        for (r in records) arr.put(r.toJson())
        prefs.edit { putString(KEY_RECORDS, arr.toString()) }
    }

    private fun publishWidgetSnapshot() {
        val st = _state.value
        val key = st.currentDateKey
        val referenceDate = ZipDailyCalendar.dateFromKey(key) ?: ZipDailyCalendar.todayPacific()
        val activeChallenge = st.today?.takeIf { it.dateKey == key }
        val lastCompletion = st.records.firstOrNull { it.isStreakEligible }?.dateKey
        val snapshot = ZipWidgetSnapshot(
            dateKey = key,
            puzzleNumber = activeChallenge?.number ?: ZipDailyCalendar.puzzleNumber(referenceDate),
            boardSize = activeChallenge?.puzzle?.size ?: ZipDailyCalendar.boardSize(referenceDate),
            difficulty = activeChallenge?.puzzle?.difficulty?.rawValue
                ?: ZipDailyCalendar.difficulty(referenceDate),
            currentStreak = st.currentStreak,
            longestStreak = st.longestStreak,
            completionCount = st.completionCount,
            lastCompletionDateKey = lastCompletion
        )
        ZipWidgetBridge.publish(context, snapshot)
    }

    companion object {
        private const val KEY_RECORDS = "zip.daily.records.v1"
        private const val KEY_PUZZLE_CACHE = "zip.daily.puzzle-cache.v1"
    }
}
