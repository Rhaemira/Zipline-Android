package com.example.ui.screens

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.daily.ZipAchievement
import com.example.daily.ZipAchievementCatalog
import com.example.daily.ZipAchievementIcon
import com.example.daily.ZipDailyCalendar
import com.example.daily.ZipDailyChallenge
import com.example.data.ZipDailyChallengeState
import com.example.data.ZipDailyChallengeStore
import com.example.data.ZipSettingsState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.viewmodel.ZipGameViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DailyChallengeScreen(
    dailyState: ZipDailyChallengeState,
    dailyStore: ZipDailyChallengeStore,
    settings: ZipSettingsState,
    onPlayChallenge: (ZipDailyChallenge) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accent = settings.accent.color
    val accentLight = settings.accent.lightColor

    var isLoadingArchive by remember { mutableStateOf(false) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        dailyStore.loadToday()
        while (true) {
            delay(30_000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    val achievements = remember(
        dailyState.completionCount,
        dailyState.longestStreak,
        dailyState.cleanCompletionCount
    ) {
        ZipAchievementCatalog.achievements(
            completionCount = dailyState.completionCount,
            longestStreak = dailyState.longestStreak,
            cleanCompletionCount = dailyState.cleanCompletionCount
        )
    }

    val archiveDates = remember(dailyState.records) {
        val today = ZipDailyCalendar.todayPacific()
        val recent = (0 until 7).map { today.minusDays(it.toLong()) }
        val completed = dailyState.records.mapNotNull { ZipDailyCalendar.dateFromKey(it.dateKey) }
        (recent + completed).distinct().sortedDescending()
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Daily Challenge") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 620.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                item {
                    DailyHeroCard(
                        dailyState = dailyState,
                        accent = accent,
                        accentLight = accentLight,
                        nowMillis = nowMillis,
                        onPlay = { challenge -> onPlayChallenge(challenge) }
                    )
                }

                item {
                    DailyStatsStrip(dailyState = dailyState)
                }

                item {
                    StreakMilestoneCard(dailyState = dailyState, accent = accent)
                }

                item {
                    AchievementsSection(achievements = achievements, accent = accent)
                }

                item {
                    ArchiveSection(
                        archiveDates = archiveDates,
                        dailyState = dailyState,
                        accent = accent,
                        isLoadingArchive = isLoadingArchive,
                        onSelectDate = { date ->
                            val key = ZipDailyCalendar.dateKey(date)
                            if (key == dailyState.currentDateKey) {
                                dailyState.today?.let(onPlayChallenge)
                            } else {
                                isLoadingArchive = true
                                scope.launch {
                                    val challenge = dailyStore.challengeFor(date)
                                    isLoadingArchive = false
                                    onPlayChallenge(challenge)
                                }
                            }
                        }
                    )
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = accent
                                )
                                Text(
                                    text = "Bring your LinkedIn puzzle",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = "Import a screenshot of LinkedIn Daily Zip and keep it alongside your daily challenges.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                "https://www.linkedin.com/games/zip".toUri()
                                            )
                                        )
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Open LinkedIn Daily Zip",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = accent
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyHeroCard(
    dailyState: ZipDailyChallengeState,
    accent: Color,
    accentLight: Color,
    nowMillis: Long,
    onPlay: (ZipDailyChallenge) -> Unit
) {
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US) }
    val nextMidnight = ZipDailyCalendar.nextMidnightInstant(Instant.ofEpochMilli(nowMillis))
    val remainingMinutes = maxOf(0L, Duration.between(Instant.ofEpochMilli(nowMillis), nextMidnight).toMinutes())
    val hours = remainingMinutes / 60
    val minutes = remainingMinutes % 60
    val countdown = if (hours > 0) "${hours}H ${minutes}M" else "${minutes}M"

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.22f), RoundedCornerShape(24.dp))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WbSunny,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "ZIPLINE DAILY",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (dailyState.completedToday) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = null,
                            tint = Color(0xFF22C55E),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Completed",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF22C55E)
                        )
                    }
                } else {
                    Text(
                        text = "NEW EVERY DAY",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val challenge = dailyState.today
            if (dailyState.isLoading || challenge == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Preparing today's puzzle…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Puzzle #${challenge.number}",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = challenge.date.format(dateFormatter),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${challenge.puzzle.size} × ${challenge.puzzle.size}  ·  ${challenge.puzzle.difficulty?.rawValue ?: "Daily"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = accent
                        )
                    }
                    MiniBoardPreview(size = challenge.puzzle.size, accent = accent)
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(accentLight, accent)))
                        .clickable { onPlay(challenge) }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("play_daily_challenge_button")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (dailyState.completedToday) {
                                Icons.Rounded.Refresh
                            } else {
                                Icons.Rounded.PlayArrow
                            },
                            contentDescription = null,
                            tint = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (dailyState.completedToday) {
                                "Play today's puzzle again"
                            } else {
                                "Play today's challenge"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = Color.White
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "NEXT PUZZLE IN $countdown",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MiniBoardPreview(size: Int, accent: Color) {
    val activeColor = remember(accent) { accent.copy(alpha = 0.75f) }
    val idleColor = remember(accent) { accent.copy(alpha = 0.16f) }
    Canvas(
        modifier = Modifier
            .size(88.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.08f))
            .padding(8.dp)
    ) {
        if (size <= 0) return@Canvas
        val gap = 3.dp.toPx()
        val cellW = (this.size.width - gap * (size - 1)) / size.toFloat()
        val cellH = (this.size.height - gap * (size - 1)) / size.toFloat()
        val side = minOf(cellW, cellH).coerceAtLeast(0f)
        val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        for (r in 0 until size) {
            val top = r * (side + gap)
            for (c in 0 until size) {
                val idx = r * size + c
                drawRoundRect(
                    color = if (idx % 3 == 0) activeColor else idleColor,
                    topLeft = Offset(c * (side + gap), top),
                    size = Size(side, side),
                    cornerRadius = radius
                )
            }
        }
    }
}

@Composable
private fun DailyStatsStrip(dailyState: ZipDailyChallengeState) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatColumn(
                value = "${dailyState.currentStreak}",
                label = "DAY STREAK",
                icon = Icons.Rounded.LocalFireDepartment,
                color = Color(0xFFFF9800),
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(40.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
            StatColumn(
                value = "${dailyState.completionCount}",
                label = "COMPLETED",
                icon = Icons.Rounded.CheckCircle,
                color = Color(0xFF22C55E),
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(40.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
            StatColumn(
                value = "${dailyState.longestStreak}",
                label = "BEST STREAK",
                icon = Icons.Rounded.EmojiEvents,
                color = Color(0xFFEAB308),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StatColumn(
    value: String,
    label: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Text(
                text = value,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                color = color
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StreakMilestoneCard(dailyState: ZipDailyChallengeState, accent: Color) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.MilitaryTech,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Streak milestone",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                val milestone = dailyState.nextStreakMilestone
                Text(
                    text = if (milestone != null) "$milestone days" else "Legendary",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (milestone != null) accent else Color(0xFFFF9800)
                )
            }

            val milestone = dailyState.nextStreakMilestone
            if (milestone != null) {
                val fraction = (dailyState.currentStreak.toFloat() / milestone.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                )
                val remaining = maxOf(0, milestone - dailyState.currentStreak)
                val plural = if (remaining == 1) "" else "s"
                Text(
                    text = "$remaining more consecutive day$plural to reach your next milestone",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = "You've reached every current streak milestone. Keep the chain alive.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Verified,
                        contentDescription = null,
                        tint = Color(0xFF22C55E),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "${dailyState.cleanCompletionCount} clean",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF22C55E)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lightbulb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "${dailyState.assistedCompletionCount} assisted",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AchievementsSection(achievements: List<ZipAchievement>, accent: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Achievements",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${achievements.count { it.isUnlocked }} / ${achievements.size} UNLOCKED",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            achievements.chunked(2).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { achievement ->
                        AchievementCard(
                            achievement = achievement,
                            accent = accent,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun AchievementCard(
    achievement: ZipAchievement,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val iconVector = when (achievement.icon) {
        ZipAchievementIcon.ROUTE -> Icons.Rounded.Route
        ZipAchievementIcon.FLAME -> Icons.Rounded.LocalFireDepartment
        ZipAchievementIcon.CALENDAR -> Icons.Rounded.CalendarMonth
        ZipAchievementIcon.MEDAL -> Icons.Rounded.MilitaryTech
        ZipAchievementIcon.SEAL -> Icons.Rounded.Verified
        ZipAchievementIcon.CROWN -> Icons.Rounded.WorkspacePremium
    }

    Surface(
        shape = RoundedCornerShape(17.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier.border(
            1.dp,
            if (achievement.isUnlocked) accent.copy(alpha = 0.28f)
            else MaterialTheme.colorScheme.outlineVariant,
            RoundedCornerShape(17.dp)
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            (if (achievement.isUnlocked) accent else MaterialTheme.colorScheme.onSurfaceVariant)
                                .copy(alpha = 0.12f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (achievement.isUnlocked) iconVector else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = if (achievement.isUnlocked) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (achievement.isUnlocked) {
                    Icon(
                        imageVector = Icons.Rounded.Verified,
                        contentDescription = "Unlocked",
                        tint = Color(0xFF22C55E),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Text(
                text = achievement.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = achievement.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            LinearProgressIndicator(
                progress = { achievement.fractionCompleted },
                color = if (achievement.isUnlocked) Color(0xFF22C55E) else accent,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
            )
            Text(
                text = "${minOf(achievement.progress, achievement.target)} / ${achievement.target}",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ArchiveSection(
    archiveDates: List<LocalDate>,
    dailyState: ZipDailyChallengeState,
    accent: Color,
    isLoadingArchive: Boolean,
    onSelectDate: (LocalDate) -> Unit
) {
    val weekdayFmt = remember { DateTimeFormatter.ofPattern("EEE", Locale.US) }
    val monthDayFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Puzzle archive",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "RECENT + COMPLETED",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                archiveDates.forEachIndexed { idx, date ->
                    val key = ZipDailyCalendar.dateKey(date)
                    val record = dailyState.recordFor(key)
                    val isToday = key == dailyState.currentDateKey

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isLoadingArchive) { onSelectDate(date) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .size(width = 40.dp, height = 44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(accent.copy(alpha = 0.10f)),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = date.format(weekdayFmt).uppercase(Locale.US),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = date.dayOfMonth.toString(),
                                fontFamily = SpaceGroteskFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isToday) "Today" else date.format(monthDayFmt),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (record != null) {
                                    ZipGameViewModel.formatDuration(record.elapsedSeconds) +
                                        if (record.isAssisted) " · Assisted" else " · Clean solve"
                                } else {
                                    "Ready to play"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (record != null) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Completed",
                                tint = Color(0xFF22C55E)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Open",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (idx < archiveDates.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(start = 52.dp))
                    }
                }
            }
        }
    }
}
