package com.example.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import com.example.MainActivity
import com.example.R
import com.example.data.ZipSettingsStore

class DailyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val settings = ZipSettingsStore(context).state.value
            if (settings.dailyReminderEnabled) {
                ZipReminderScheduler.configure(
                    context,
                    enabled = true,
                    hour = settings.reminderHour,
                    minute = settings.reminderMinute
                )
            }
            com.example.widget.DailyZipWidgetProvider.refreshAll(context)
            return
        }

        com.example.widget.DailyZipWidgetProvider.refreshAll(context)
        if (!ZipReminderScheduler.hasNotificationPermission(context)) return
        ZipReminderScheduler.ensureChannel(context)

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = "zipline://daily".toUri()
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingTap = PendingIntent.getActivity(
            context,
            1001,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, ZipReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_zipline)
            .setContentTitle("Your daily Zip is ready")
            .setContentText("A fresh route is waiting. Keep your streak alive.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingTap)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(ZipReminderScheduler.NOTIFICATION_ID, notification)
    }

    companion object {
        const val ACTION_SHOW_REMINDER = "com.example.zipline.ACTION_SHOW_REMINDER"
    }
}
