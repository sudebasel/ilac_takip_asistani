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

        // Günlük hatırlatma devam etsin: bir sonraki günün alarmını şimdiden kur.
        AlarmHelper.scheduleDailyAlarm(context, med)

        try {
            // Bildirim + kullanıcı butona basana kadar döngüde alarm sesi
            AlarmSoundService.start(context, med.id)
        } catch (_: Exception) {
            // Ön plan servisi başlatılamazsa en azından normal bildirimi göster.
            try {
                NotificationManagerCompat.from(context).notify(
                    med.id.hashCode(),
                    AlarmSoundService.buildNotification(context, med)
                )
            } catch (_: SecurityException) {
                // Bildirim izni yoksa yapılacak bir şey yok.
            }
        }
    }
}
