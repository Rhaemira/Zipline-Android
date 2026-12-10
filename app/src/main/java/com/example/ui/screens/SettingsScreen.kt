package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.ZipAccent
import com.example.data.ZipAppearance
import com.example.data.ZipSettingsState
import com.example.data.ZipStatsState
import com.example.notifications.ZipLiveActivityController
import com.example.notifications.ZipReminderScheduler
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.ZipGameViewModel
import java.util.Locale

private data class FormattedBestRecord(
    val key: String,
    val title: String,
    val wallsBadge: String,
    val formattedTime: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: ZipSettingsState,
    stats: ZipStatsState,
    onSetAppearance: (ZipAppearance) -> Unit,
    onSetAccent: (ZipAccent) -> Unit,
    onSetHaptics: (Boolean) -> Unit,
    onSetLiveActivity: (Boolean) -> Unit,
    onConfigureReminder: (Boolean, Int, Int) -> Boolean,
    onResetStats: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val accent = settings.accent.color

    var showTimePicker by remember { mutableStateOf(false) }
    var showPermissionDialog by remember { mutableStateOf(false) }
    var pendingLivePermissionEnable by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (pendingLivePermissionEnable) {
            pendingLivePermissionEnable = false
            if (granted) {
                onSetLiveActivity(true)
            } else {
                onSetLiveActivity(false)
                showPermissionDialog = true
            }
        } else if (granted) {
            onConfigureReminder(true, settings.reminderHour, settings.reminderMinute)
        } else {
            onConfigureReminder(false, settings.reminderHour, settings.reminderMinute)
            showPermissionDialog = true
        }
    }

    val bestRecords = remember(stats.bestTimes) {
        stats.bestTimes.entries
            .mapNotNull { (key, time) ->
                val parts = key.split("|")
                if (parts.size != 3) return@mapNotNull null
                val sizeLabel = parts[0].replace("x", "×")
                val diffLabel = parts[1]
                val wallsBadge = if (parts[2] == "walls") "Walls" else "Open"
                FormattedBestRecord(
                    key = key,
                    title = "$sizeLabel · $diffLabel",
                    wallsBadge = wallsBadge,
                    formattedTime = ZipGameViewModel.formatDuration(time)
                )
            }
            .sortedBy { it.title }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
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
                    SettingsSection(title = "APPEARANCE") {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_appearance_segmented")
                            ) {
                                ZipAppearance.entries.forEachIndexed { idx, mode ->
                                    SegmentedButton(
                                        selected = settings.appearance == mode,
                                        onClick = { onSetAppearance(mode) },
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = idx,
                                            count = ZipAppearance.entries.size
                                        )
                                    ) {
                                        Text(mode.title)
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Accent",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    ZipAccent.entries.forEach { choice ->
                                        val selected = settings.accent == choice
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .clickable { onSetAccent(choice) }
                                                .testTag("accent_${choice.rawValue}"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .border(
                                                        width = if (selected) 2.5.dp else 0.dp,
                                                        color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                                        shape = CircleShape
                                                    )
                                                    .padding(if (selected) 3.dp else 0.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        Brush.linearGradient(
                                                            listOf(choice.lightColor, choice.color)
                                                        )
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (selected) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = "${choice.title} selected",
                                                        tint = Color.White,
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
                }

                item {
                    SettingsSection(title = "FEEDBACK") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Haptics",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = settings.hapticsEnabled,
                                onCheckedChange = onSetHaptics,
                                modifier = Modifier.testTag("settings_haptics_switch")
                            )
                        }
                    }
                }

                item {
                    SettingsSection(title = "DAILY RHYTHM & LIVE ACTIVITY") {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = null,
                                    tint = accent
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Live Puzzle Activity",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "Show live timer, cell progress, and pause control on Dynamic Island / Live Updates, lock screen, and status bar when leaving the app.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.liveActivityEnabled && ZipReminderScheduler.hasNotificationPermission(context),
                                    onCheckedChange = { enable ->
                                        if (!enable) {
                                            onSetLiveActivity(false)
                                        } else if (ZipReminderScheduler.hasNotificationPermission(context)) {
                                            onSetLiveActivity(true)
                                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            pendingLivePermissionEnable = true
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            showPermissionDialog = true
                                        }
                                    },
                                    modifier = Modifier.testTag("settings_live_activity_switch")
                                )
                            }
                            if (Build.VERSION.SDK_INT >= 36 &&
                                settings.liveActivityEnabled &&
                                ZipReminderScheduler.hasNotificationPermission(context) &&
                                !ZipLiveActivityController.canPostPromotedUpdates(context)
                            ) {
                                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val promoIntent = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            }
                                            try {
                                                context.startActivity(promoIntent)
                                            } catch (_: Exception) {
                                                context.startActivity(
                                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                                    }
                                                )
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp)
                                        .testTag("settings_promoted_live_row"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Allow Live Chip in system settings",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = accent,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = null,
                                    tint = accent
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Daily reminder",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "A gentle nudge so your streak never slips.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.dailyReminderEnabled,
                                    onCheckedChange = { enable ->
                                        if (!enable) {
                                            onConfigureReminder(false, settings.reminderHour, settings.reminderMinute)
                                        } else if (ZipReminderScheduler.hasNotificationPermission(context)) {
                                            onConfigureReminder(true, settings.reminderHour, settings.reminderMinute)
                                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            showPermissionDialog = true
                                        }
                                    },
                                    modifier = Modifier.testTag("settings_reminder_switch")
                                )
                            }

                            if (settings.dailyReminderEnabled) {
                                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showTimePicker = true }
                                        .padding(horizontal = 16.dp, vertical = 14.dp)
                                        .testTag("settings_reminder_time_row"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Remind me at",
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = formatTime12Or24(settings.reminderHour, settings.reminderMinute),
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = accent
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    SettingsSection(title = "HOME SCREEN WIDGETS") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Widgets,
                                contentDescription = null,
                                tint = accent
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "3 Zipline widgets available",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Touch and hold your home screen and choose Widgets to add Daily Zip (challenge & route art), Zip Streak (compact counter), or Zip Arena & Stats (solve stats & quick play).",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                item {
                    SettingsSection(title = "STATISTICS") {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Puzzles solved",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${stats.solvedCount}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }

                            bestRecords.forEach { rec ->
                                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = rec.title,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = accent.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = rec.wallsBadge,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = accent,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    Text(
                                        text = rec.formattedTime,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                            }

                            if (stats.solvedCount > 0 || stats.bestTimes.isNotEmpty()) {
                                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showResetDialog = true }
                                        .padding(horizontal = 16.dp, vertical = 14.dp)
                                        .testTag("settings_reset_stats_button")
                                ) {
                                    Text(
                                        text = "Reset statistics",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    SettingsSection(title = "ABOUT") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Version",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = settings.reminderHour,
            initialMinute = settings.reminderMinute
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Remind me at") },
            text = { TimePicker(state = pickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showTimePicker = false
                        onConfigureReminder(true, pickerState.hour, pickerState.minute)
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDialog = false },
            title = { Text("Notifications are off") },
            text = {
                Text("Allow notifications for Zipline in Android Settings to receive daily reminders.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPermissionDialog = false
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        }
                        context.startActivity(intent)
                    }
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionDialog = false }) {
                    Text("Not now")
                }
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset all statistics?") },
            text = { Text("Your solved count and personal best times will be permanently cleared.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        onResetStats()
                    }
                ) {
                    Text("Reset", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            content()
        }
    }
}

private fun formatTime12Or24(hour: Int, minute: Int): String {
    val amPm = if (hour < 12) "AM" else "PM"
    val h12 = when (val mod = hour % 12) {
        0 -> 12
        else -> mod
    }
    return String.format(Locale.US, "%d:%02d %s", h12, minute, amPm)
}
