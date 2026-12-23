package com.example.ilactakipasistani.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.example.ilactakipasistani.data.MedicineStorage

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val medId = intent.getStringExtra(AlarmHelper.EXTRA_MEDICINE_ID) ?: return
        val med = MedicineStorage.findById(context, medId) ?: return
        val time = intent.getStringExtra(AlarmHelper.EXTRA_TIME)
            ?: AlarmHelper.nextTime(med.scheduleTimes)

        // Günlük hatırlatma devam etsin: aynı doz saati için yarının alarmını şimdiden kur.
        AlarmHelper.scheduleDailyAlarm(context, med.id, time)

        try {
            // Bildirim + kullanıcı butona basana kadar döngüde alarm sesi
            AlarmSoundService.start(context, med.id, time)
        } catch (_: Exception) {
            // Ön plan servisi başlatılamazsa en azından normal bildirimi göster.
            try {
                NotificationManagerCompat.from(context).notify(
                    AlarmHelper.notificationId(med.id, time),
                    AlarmSoundService.buildNotification(context, med, time)
                )
            } catch (_: SecurityException) {
                // Bildirim izni yoksa yapılacak bir şey yok.
            }
        }
    }
}
