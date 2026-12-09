package com.example.daily

enum class ZipAchievementIcon {
    ROUTE,
    FLAME,
    CALENDAR,
    MEDAL,
    SEAL,
    CROWN
}

data class ZipAchievement(
    val id: String,
    val title: String,
    val detail: String,
    val icon: ZipAchievementIcon,
    val progress: Int,
    val target: Int
) {
    val isUnlocked: Boolean get() = progress >= target
    val fractionCompleted: Float
        get() = (progress.toFloat() / maxOf(target, 1).toFloat()).coerceIn(0f, 1f)
}

object ZipAchievementCatalog {
    fun achievements(
        completionCount: Int,
        longestStreak: Int,
        cleanCompletionCount: Int
    ): List<ZipAchievement> = listOf(
        ZipAchievement(
            id = "first-route",
            title = "First Route",
            detail = "Complete your first daily puzzle",
            icon = ZipAchievementIcon.ROUTE,
            progress = completionCount,
            target = 1
        ),
        ZipAchievement(
            id = "steady-hands",
            title = "Steady Hands",
            detail = "Complete 3 daily puzzles in a row",
            icon = ZipAchievementIcon.FLAME,
            progress = longestStreak,
            target = 3
        ),
        ZipAchievement(
            id = "week-warrior",
            title = "Week Warrior",
            detail = "Reach a 7-day streak",
            icon = ZipAchievementIcon.CALENDAR,
            progress = longestStreak,
            target = 7
        ),
        ZipAchievement(
            id = "month-of-focus",
            title = "Month of Focus",
            detail = "Reach a 30-day streak",
            icon = ZipAchievementIcon.MEDAL,
            progress = longestStreak,
            target = 30
        ),
        ZipAchievement(
            id = "clean-lines",
            title = "Clean Lines",
            detail = "Finish 10 daily puzzles without hints",
            icon = ZipAchievementIcon.SEAL,
            progress = cleanCompletionCount,
            target = 10
        ),
        ZipAchievement(
            id = "century-club",
            title = "Century Club",
            detail = "Complete 100 daily puzzles",
            icon = ZipAchievementIcon.CROWN,
            progress = completionCount,
            target = 100
        )
    )
}
