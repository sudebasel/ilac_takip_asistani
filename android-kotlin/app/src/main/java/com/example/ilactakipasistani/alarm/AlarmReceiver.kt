package com.example.ilactakipasistani.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.ilactakipasistani.R
import com.example.ilactakipasistani.data.MedicineStorage
import com.example.ilactakipasistani.ui.GrandmaAlertActivity

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val medId = intent.getStringExtra(AlarmHelper.EXTRA_MEDICINE_ID) ?: return
        val med = MedicineStorage.findById(context, medId) ?: return

        ensureChannel(context)

        val openIntent = Intent(context, GrandmaAlertActivity::class.java).apply {
            putExtra(AlarmHelper.EXTRA_MEDICINE_ID, med.id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            med.id.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_pill)
            .setContentTitle("İlaç Vakti: ${med.name}")
            .setContentText("${med.dose} • ${med.note.ifBlank { "Saat ${med.time}" }}")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPending)

        val photoBitmap = MedicineStorage.decodeScaledBitmap(med.photoPath, maxSize = 800)
        if (photoBitmap != null) {
            builder.setLargeIcon(photoBitmap)
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(photoBitmap)
                    .setSummaryText("${med.name} (${med.colorName} Kutu) - ${med.dose}")
            )
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(med.id.hashCode(), builder.build())
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "İlaç Hatırlatmaları",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "İlaç saati geldiğinde kutu fotoğrafı ile bildirim gösterir."
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "ilac_alarm_channel"
    }
}
