package com.example.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import com.example.MainActivity
import com.example.R
import com.example.data.ZipAccent
import com.example.viewmodel.ZipGameUiState
import com.example.viewmodel.ZipGameViewModel
import com.example.viewmodel.ZipSessionPhase
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

enum class ZipLiveAction {
    PAUSE,
    RESUME,
    DISMISSED
}

object ZipLiveSessionBus {
    private val _actions = MutableSharedFlow<ZipLiveAction>(extraBufferCapacity = 8)
    val actions: SharedFlow<ZipLiveAction> = _actions.asSharedFlow()

    fun dispatch(action: ZipLiveAction) {
        _actions.tryEmit(action)
    }
}

class ZipLiveActivityActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PAUSE -> ZipLiveSessionBus.dispatch(ZipLiveAction.PAUSE)
            ACTION_RESUME -> ZipLiveSessionBus.dispatch(ZipLiveAction.RESUME)
            ACTION_DISMISS -> {
                ZipLiveActivityController.clear(context)
                ZipLiveSessionBus.dispatch(ZipLiveAction.DISMISSED)
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.example.zipline.LIVE_PAUSE"
        const val ACTION_RESUME = "com.example.zipline.LIVE_RESUME"
        const val ACTION_DISMISS = "com.example.zipline.LIVE_DISMISS"
    }
}

object ZipLiveActivityController {
    const val CHANNEL_ID = "zipline_live_activity"
    const val NOTIFICATION_ID = 4301

    private const val RC_OPEN = 4310
    private const val RC_PAUSE = 4311
    private const val RC_RESUME = 4312
    private const val RC_DISMISS = 4313

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.live_activity_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.live_activity_channel_desc)
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    fun canPostPromotedUpdates(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return ZipReminderScheduler.hasNotificationPermission(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return false
        return try {
            ZipReminderScheduler.hasNotificationPermission(context) &&
                manager.canPostPromotedNotifications()
        } catch (_: Throwable) {
            ZipReminderScheduler.hasNotificationPermission(context)
        }
    }

    fun update(
        context: Context,
        state: ZipGameUiState,
        accent: ZipAccent,
        liveActivityEnabled: Boolean,
        isAppInForeground: Boolean = true
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val isActivePuzzle = (state.phase == ZipSessionPhase.PLAYING || state.phase == ZipSessionPhase.PAUSED) &&
            state.hasStarted
        val shouldShow = liveActivityEnabled &&
            ZipReminderScheduler.hasNotificationPermission(context) &&
            (isActivePuzzle || (state.phase == ZipSessionPhase.COMPLETED && state.hasStarted))

        if (!shouldShow) {
            manager.cancel(NOTIFICATION_ID)
            stopTaskMonitor(context)
            return
        }

        ensureChannel(context)
        if (isActivePuzzle && isAppInForeground) {
            startTaskMonitor(context)
        } else if (state.phase == ZipSessionPhase.COMPLETED) {
            stopTaskMonitor(context)
        }

        val cellCount = maxOf(1, state.puzzle.cellCount)
        val filled = state.path.size.coerceIn(0, cellCount)
        val pct = ((filled * 100f) / cellCount.toFloat()).toInt().coerceIn(0, 100)
        val totalCheckpoints = maxOf(1, state.puzzle.checkpoints.size)
        val nextCp = minOf(state.nextCheckpoint, totalCheckpoints)
        val accentArgb = AndroidColor.rgb(
            (accent.red * 255).toInt(),
            (accent.green * 255).toInt(),
            (accent.blue * 255).toInt()
        )

        val title = when {
            state.phase == ZipSessionPhase.COMPLETED -> {
                if (state.activeDailyDateKey != null) {
                    "Daily Zip Solved!"
                } else {
                    "Zipline ${state.puzzle.size}×${state.puzzle.size} Solved!"
                }
            }
            state.phase == ZipSessionPhase.PAUSED -> {
                if (state.activeDailyDateKey != null) {
                    "Paused · Daily Zip"
                } else {
                    "Paused · ${state.puzzleDescription}"
                }
            }
            state.activeDailyDateKey != null -> "Daily Zip · $pct%"
            else -> "Zipline · ${state.puzzleDescription}"
        }

        val contentText = when (state.phase) {
            ZipSessionPhase.COMPLETED -> {
                "All $cellCount cells connected in ${ZipGameViewModel.formatDuration(state.elapsedSeconds)}"
            }
            ZipSessionPhase.PAUSED -> {
                "$filled/$cellCount cells ($pct%) · Paused at ${ZipGameViewModel.formatDuration(state.elapsedSeconds)}"
            }
            else -> {
                "$filled/$cellCount cells ($pct%) · Next #$nextCp"
            }
        }

        val shortChipText = when (state.phase) {
            ZipSessionPhase.COMPLETED -> "Done"
            ZipSessionPhase.PAUSED -> "Paused"
            else -> "$filled/$cellCount"
        }

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = (if (state.activeDailyDateKey != null) "zipline://daily" else "zipline://play").toUri()
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingTap = PendingIntent.getActivity(
            context,
            RC_OPEN,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, ZipLiveActivityActionReceiver::class.java).apply {
            action = ZipLiveActivityActionReceiver.ACTION_DISMISS
        }
        val pendingDismiss = PendingIntent.getBroadcast(
            context,
            RC_DISMISS,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleActionIntent = Intent(context, ZipLiveActivityActionReceiver::class.java).apply {
            action = if (state.phase == ZipSessionPhase.PAUSED) {
                ZipLiveActivityActionReceiver.ACTION_RESUME
            } else {
                ZipLiveActivityActionReceiver.ACTION_PAUSE
            }
        }
        val toggleRequestCode = if (state.phase == ZipSessionPhase.PAUSED) RC_RESUME else RC_PAUSE
        val toggleLabel = if (state.phase == ZipSessionPhase.PAUSED) "Resume" else "Pause"
        val togglePending = PendingIntent.getBroadcast(
            context,
            toggleRequestCode,
            toggleActionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isPlaying = state.phase == ZipSessionPhase.PLAYING
        val startWhenMs = System.currentTimeMillis() - (state.elapsedSeconds * 1000.0).toLong()

        val notification = if (Build.VERSION.SDK_INT >= 36) {
            val trackerIcon = Icon.createWithResource(context, R.drawable.ic_stat_zipline)
            val progressStyle = Notification.ProgressStyle()
                .setStyledByProgress(true)
                .setProgress(filled)
                .setProgressTrackerIcon(trackerIcon)
                .setProgressSegments(
                    listOf(
                        Notification.ProgressStyle.Segment(cellCount).setColor(accentArgb)
                    )
                )
                .apply {
                    if (totalCheckpoints > 2 && cellCount > 2) {
                        val step = cellCount / totalCheckpoints
                        val points = (1 until totalCheckpoints).mapNotNull { cpIdx ->
                            val pos = cpIdx * step
                            if (pos in 1 until cellCount) {
                                Notification.ProgressStyle.Point(pos).setColor(
                                    if (filled >= pos) accentArgb else AndroidColor.LTGRAY
                                )
                            } else {
                                null
                            }
                        }
                        if (points.isNotEmpty()) {
                            setProgressPoints(points)
                        }
                    }
                }

            val extras = Bundle().apply {
                putBoolean(
                    "android.requestPromotedOngoing",
                    isPlaying || state.phase == ZipSessionPhase.PAUSED
                )
            }

            Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_zipline)
                .setColor(accentArgb)
                .setContentTitle(title)
                .setContentText(contentText)
                .setSubText(if (isPlaying) "Live Route" else if (state.phase == ZipSessionPhase.PAUSED) "Paused" else "Completed")
                .setShortCriticalText(shortChipText)
                .setOngoing(state.phase != ZipSessionPhase.COMPLETED)
                .setOnlyAlertOnce(true)
                .setAutoCancel(state.phase == ZipSessionPhase.COMPLETED)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(pendingTap)
                .setDeleteIntent(pendingDismiss)
                .addExtras(extras)
                .setStyle(progressStyle)
                .apply {
                    if (isPlaying) {
                        setWhen(startWhenMs)
                        setShowWhen(true)
                        setUsesChronometer(true)
                        setChronometerCountDown(false)
                    } else {
                        setShowWhen(false)
                        setUsesChronometer(false)
                    }
                    if (state.phase != ZipSessionPhase.COMPLETED) {
                        addAction(
                            Notification.Action.Builder(
                                null,
                                toggleLabel,
                                togglePending
                            ).build()
                        )
                    }
                }
                .build()
        } else {
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_zipline)
                .setColor(accentArgb)
                .setContentTitle(title)
                .setContentText(contentText)
                .setSubText(shortChipText)
                .setOngoing(state.phase != ZipSessionPhase.COMPLETED)
                .setOnlyAlertOnce(true)
                .setAutoCancel(state.phase == ZipSessionPhase.COMPLETED)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setProgress(cellCount, filled, false)
                .setContentIntent(pendingTap)
                .setDeleteIntent(pendingDismiss)

            if (isPlaying) {
                builder.setWhen(startWhenMs)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
            } else {
                builder.setShowWhen(false)
                    .setUsesChronometer(false)
            }

            if (state.phase != ZipSessionPhase.COMPLETED) {
                builder.addAction(0, toggleLabel, togglePending)
            }
            builder.build()
        }

        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: Exception) {
        }
    }

    private fun startTaskMonitor(context: Context) {
        try {
            context.startService(Intent(context, ZipLiveSessionService::class.java))
        } catch (_: Exception) {
        }
    }

    private fun stopTaskMonitor(context: Context) {
        try {
            context.stopService(Intent(context, ZipLiveSessionService::class.java))
        } catch (_: Exception) {
        }
    }

    fun clear(context: Context) {
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {
        }
        stopTaskMonitor(context)
    }
}
