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

    fun scheduleDailyAlarm(context: Context, item: MedicineItem) {
        val parts = item.time.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: 8
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_MONTH, 1)
            }
        }
        scheduleAt(context, item.id, cal.timeInMillis)
    }

    fun scheduleTestInSeconds(context: Context, item: MedicineItem, seconds: Int = 5) {
        val triggerAt = System.currentTimeMillis() + seconds * 1000L
        scheduleAt(context, item.id, triggerAt)
    }

    fun cancelAlarm(context: Context, medicineId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(buildPendingIntent(context, medicineId))
        AlarmSoundService.stop(context)
    }

    private fun scheduleAt(context: Context, medicineId: String, triggerAtMillis: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = buildPendingIntent(context, medicineId)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    private fun buildPendingIntent(context: Context, medicineId: String): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_MEDICINE_ID, medicineId)
        }
        return PendingIntent.getBroadcast(
            context,
            medicineId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
