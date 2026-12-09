package com.example.alarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.MainActivity
import com.example.R
import com.example.model.WakeAlarm
import java.time.DayOfWeek
import java.time.ZonedDateTime

object ButlerAlarmScheduler {

    const val ACTION_WAKE_ALARM = "com.example.ACTION_AUREL_WAKE_ALARM"
    const val EXTRA_WAKE_ALARM_TRIGGERED = "extra_wake_alarm_triggered"
    const val EXTRA_ALARM_HOUR = "extra_alarm_hour"
    const val EXTRA_ALARM_MINUTE = "extra_alarm_minute"
    const val EXTRA_ALARM_MODE = "extra_alarm_mode"
    const val EXTRA_AUTO_BRIEFING = "extra_auto_briefing"
    const val EXTRA_VOICE_GENDER = "extra_voice_gender"
    const val EXTRA_VOLUME_PERCENT = "extra_volume_percent"
    const val NOTIFICATION_CHANNEL_ID = "aurel_wake_alarm_channel"
    private const val ALARM_REQUEST_CODE = 7001

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    context.getString(R.string.alarm_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.alarm_channel_description)
                    enableVibration(true)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return alarmManager.canScheduleExactAlarms()
    }

    data class ScheduleStatus(
        val scheduled: Boolean,
        val exactGranted: Boolean,
        val nextTriggerEpochMs: Long?
    )

    fun scheduleOrCancel(context: Context, alarm: WakeAlarm): ScheduleStatus {
        ensureNotificationChannel(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val broadcastIntent = Intent(context, ButlerAlarmReceiver::class.java).apply {
            action = ACTION_WAKE_ALARM
            putExtra(EXTRA_ALARM_HOUR, alarm.hour)
            putExtra(EXTRA_ALARM_MINUTE, alarm.minute)
            putExtra(EXTRA_ALARM_MODE, alarm.wakeMode)
            putExtra(EXTRA_AUTO_BRIEFING, alarm.autoBriefing)
            putExtra(EXTRA_VOICE_GENDER, alarm.voiceGender)
            putExtra(EXTRA_VOLUME_PERCENT, alarm.volumePercent)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            broadcastIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (!alarm.enabled) {
            alarmManager.cancel(pendingIntent)
            return ScheduleStatus(
                scheduled = false,
                exactGranted = canScheduleExactAlarms(context),
                nextTriggerEpochMs = null
            )
        }

        val triggerTimeMs = computeNextTriggerEpochMs(alarm.hour, alarm.minute, alarm.daysOfWeek)
        val exactOk = canScheduleExactAlarms(context)

        val showAppIntent = PendingIntent.getActivity(
            context,
            ALARM_REQUEST_CODE + 1,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WAKE_ALARM_TRIGGERED, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (exactOk) {
            val info = AlarmManager.AlarmClockInfo(triggerTimeMs, showAppIntent)
            alarmManager.setAlarmClock(info, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerTimeMs,
                pendingIntent
            )
        }

        return ScheduleStatus(
            scheduled = true,
            exactGranted = exactOk,
            nextTriggerEpochMs = triggerTimeMs
        )
    }

    fun computeNextTriggerEpochMs(hour: Int, minute: Int, days: List<String>): Long {
        val now = ZonedDateTime.now()
        var candidate = now.withHour(hour.coerceIn(0, 23))
            .withMinute(minute.coerceIn(0, 59))
            .withSecond(0)
            .withNano(0)

        if (!candidate.isAfter(now)) {
            candidate = candidate.plusDays(1)
        }

        if (days.isNotEmpty()) {
            val allowedDays = days.mapNotNull { code ->
                when (code) {
                    "MON" -> DayOfWeek.MONDAY
                    "TUE" -> DayOfWeek.TUESDAY
                    "WED" -> DayOfWeek.WEDNESDAY
                    "THU" -> DayOfWeek.THURSDAY
                    "FRI" -> DayOfWeek.FRIDAY
                    "SAT" -> DayOfWeek.SATURDAY
                    "SUN" -> DayOfWeek.SUNDAY
                    else -> null
                }
            }.toSet()
            if (allowedDays.isNotEmpty()) {
                var safety = 0
                while (candidate.dayOfWeek !in allowedDays && safety < 8) {
                    candidate = candidate.plusDays(1)
                    safety++
                }
            }
        }

        return candidate.toInstant().toEpochMilli()
    }
}
