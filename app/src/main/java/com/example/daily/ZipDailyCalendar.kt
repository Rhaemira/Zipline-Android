package com.example.daily

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

object ZipDailyCalendar {
    val pacificZone: ZoneId = ZoneId.of("America/Los_Angeles")
    private val keyFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

    fun todayPacific(now: Instant = Instant.now()): LocalDate =
        now.atZone(pacificZone).toLocalDate()

    fun dateKey(date: LocalDate): String = date.format(keyFormatter)

    fun dateKey(instant: Instant = Instant.now()): String =
        dateKey(instant.atZone(pacificZone).toLocalDate())

    fun dateFromKey(key: String): LocalDate? = try {
        LocalDate.parse(key, keyFormatter)
    } catch (_: Exception) {
        null
    }

    fun puzzleNumber(date: LocalDate): Int {
        val launch = LocalDate.of(2026, 1, 1)
        val days = ChronoUnit.DAYS.between(launch, date).toInt()
        return maxOf(1, days + 1)
    }

    fun boardSize(date: LocalDate): Int {
        // Matches Swift proleptic Gregorian era day ordinal % 7 (Mon=1..Sun=0)
        return when (date.dayOfWeek.value % 7) {
            0 -> 7
            3, 5 -> 6
            2, 4 -> 6
            else -> 5
        }
    }

    fun difficulty(date: LocalDate): String {
        return when (date.dayOfWeek.value % 7) {
            0, 3, 5 -> "Hard"
            else -> "Medium"
        }
    }

    fun currentStreak(
        completedDateKeys: Set<String>,
        asOf: LocalDate = todayPacific()
    ): Int {
        val todayKey = dateKey(asOf)
        val anchorKey = if (completedDateKeys.contains(todayKey)) {
            todayKey
        } else {
            previousDateKey(asOf)
        }
        var cursor = dateFromKey(anchorKey) ?: return 0
        var count = 0
        while (completedDateKeys.contains(dateKey(cursor))) {
            count += 1
            cursor = cursor.minusDays(1)
        }
        return count
    }

    fun longestStreak(completedDateKeys: Set<String>): Int {
        val dates = completedDateKeys.mapNotNull(::dateFromKey).sorted()
        if (dates.isEmpty()) return 0

        var longest = 1
        var running = 1
        for (i in 0 until dates.size - 1) {
            if (ChronoUnit.DAYS.between(dates[i], dates[i + 1]) == 1L) {
                running += 1
                longest = maxOf(longest, running)
            } else {
                running = 1
            }
        }
        return longest
    }

    fun previousDateKey(date: LocalDate): String = dateKey(date.minusDays(1))

    fun nextMidnightInstant(now: Instant = Instant.now()): Instant {
        val pacificDate = now.atZone(pacificZone).toLocalDate()
        return pacificDate.plusDays(1).atStartOfDay(pacificZone).toInstant()
    }
}
