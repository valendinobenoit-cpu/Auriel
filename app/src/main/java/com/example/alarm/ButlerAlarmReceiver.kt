package com.example.alarm

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.WakeMode
import java.util.Locale

class ButlerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        ButlerAlarmScheduler.ensureNotificationChannel(context)

        val hour = intent?.getIntExtra(ButlerAlarmScheduler.EXTRA_ALARM_HOUR, 7) ?: 7
        val minute = intent?.getIntExtra(ButlerAlarmScheduler.EXTRA_ALARM_MINUTE, 0) ?: 0
        val modeRaw = intent?.getStringExtra(ButlerAlarmScheduler.EXTRA_ALARM_MODE)
        val autoBriefing = intent?.getBooleanExtra(ButlerAlarmScheduler.EXTRA_AUTO_BRIEFING, true) ?: true
        val voiceGender = intent?.getStringExtra(ButlerAlarmScheduler.EXTRA_VOICE_GENDER)
        val volumePercent = intent?.getIntExtra(ButlerAlarmScheduler.EXTRA_VOLUME_PERCENT, 85) ?: 85

        val formattedTime = String.format(Locale.ITALIAN, "%d:%02d", hour, minute)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(ButlerAlarmScheduler.EXTRA_WAKE_ALARM_TRIGGERED, true)
            putExtra(ButlerAlarmScheduler.EXTRA_ALARM_HOUR, hour)
            putExtra(ButlerAlarmScheduler.EXTRA_ALARM_MINUTE, minute)
            putExtra(ButlerAlarmScheduler.EXTRA_ALARM_MODE, modeRaw)
            putExtra(ButlerAlarmScheduler.EXTRA_AUTO_BRIEFING, autoBriefing)
            putExtra(ButlerAlarmScheduler.EXTRA_VOICE_GENDER, voiceGender)
            putExtra(ButlerAlarmScheduler.EXTRA_VOLUME_PERCENT, volumePercent)
        }

        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            8001,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (modeRaw == WakeMode.VOICE_AND_CHIME.name) {
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                RingtoneManager.getRingtone(context, uri)?.play()
            } catch (_: Exception) {
            }
        }

        val hasNotifPerm = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        if (hasNotifPerm) {
            val notification = NotificationCompat.Builder(context, ButlerAlarmScheduler.NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Buongiorno da AUREL ($formattedTime)")
                .setContentText("Il suo briefing mattutino è pronto. Tocchi per ascoltare AUREL.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setFullScreenIntent(fullScreenPendingIntent, true)
                .setContentIntent(fullScreenPendingIntent)
                .build()

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(9001, notification)
        }

        try {
            com.example.background.AurelBackgroundService.triggerWakeAlarmInBackground(
                context = context,
                hour = hour,
                minute = minute,
                autoBriefing = autoBriefing
            )
        } catch (_: Exception) {
        }

        try {
            context.startActivity(launchIntent)
        } catch (_: Exception) {
            // Android 10+ background activity restrictions handled gracefully via full-screen notification + background voice service
        }
    }
}
