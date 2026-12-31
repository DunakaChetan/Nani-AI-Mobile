package com.dunakachetan.nani.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.dunakachetan.nani.MainActivity
import com.dunakachetan.nani.R

/**
 * Fires local Android reminder notifications scheduled via AlarmManager.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val scheduleId = intent.getLongExtra("schedule_id", 0L)
        val title = intent.getStringExtra("title") ?: "Nani Reminder"
        val prompt = intent.getStringExtra("prompt") ?: ""

        if (scheduleId > 0L) {
            runCatching { NaniDatabase(context).deactivateSchedule(scheduleId) }
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "nani_reminders"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Nani Reminders", NotificationManager.IMPORTANCE_HIGH)
            )
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            scheduleId.toInt(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.nani_logo)
            .setContentTitle(title)
            .setContentText(prompt.ifBlank { title })
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        nm.notify(scheduleId.toInt().coerceAtLeast(1), notif)
    }
}
