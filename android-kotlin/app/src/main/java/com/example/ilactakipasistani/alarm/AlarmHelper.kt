package com.example.ilactakipasistani.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.ilactakipasistani.model.MedicineItem
import java.util.Calendar

object AlarmHelper {
    const val EXTRA_MEDICINE_ID = "extra_medicine_id"
    const val EXTRA_TIME = "extra_time"

    /** İlacın tüm günlük saatleri için ayrı alarm kurar. */
    fun scheduleDailyAlarm(context: Context, item: MedicineItem) {
        cancelLegacyAlarm(context, item.id)
        item.scheduleTimes.forEach { time ->
            scheduleDailyAlarm(context, item.id, time)
        }
    }

    /** Belirtilen tek bir doz saati için sonraki alarmı kurar. */
    fun scheduleDailyAlarm(context: Context, medicineId: String, time: String) {
        scheduleAt(context, medicineId, time, nextTriggerMillis(time))
    }

    fun scheduleTestInSeconds(
        context: Context,
        item: MedicineItem,
        time: String,
        seconds: Int = 5
    ) {
        val triggerAt = System.currentTimeMillis() + seconds * 1000L
        scheduleAt(context, item.id, time, triggerAt)
    }

    fun cancelAlarm(context: Context, item: MedicineItem) {
        item.scheduleTimes.forEach { time ->
            cancelPendingIntent(context, item.id, time)
        }
        cancelLegacyAlarm(context, item.id)
        AlarmSoundService.stop(context)
    }

    fun nextTime(times: List<String>): String {
        val sorted = times.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        if (sorted.isEmpty()) return "08:00"
        val now = Calendar.getInstance()
        val nowMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        return sorted.firstOrNull { (minutesOfDay(it) ?: -1) >= nowMinutes } ?: sorted.first()
    }

    fun minutesOfDay(time: String): Int? {
        val parts = time.trim().split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    fun notificationId(medicineId: String, time: String): Int = "$medicineId|$time".hashCode()

    private fun nextTriggerMillis(time: String): Long {
        val minutes = minutesOfDay(time) ?: (8 * 60)
        val hour = minutes / 60
        val minute = minutes % 60
        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_MONTH, 1)
            }
        }.timeInMillis
    }

    private fun scheduleAt(
        context: Context,
        medicineId: String,
        time: String,
        triggerAtMillis: Long
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = buildPendingIntent(context, medicineId, time)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    private fun buildPendingIntent(
        context: Context,
        medicineId: String,
        time: String
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_MEDICINE_ID, medicineId)
            putExtra(EXTRA_TIME, time)
        }
        return PendingIntent.getBroadcast(
            context,
            notificationId(medicineId, time),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancelPendingIntent(context: Context, medicineId: String, time: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId(medicineId, time),
            Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    /** Eski sürümde saat ayrımı olmadan kurulan alarmı temizler. */
    private fun cancelLegacyAlarm(context: Context, medicineId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            medicineId.hashCode(),
            Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }
}
