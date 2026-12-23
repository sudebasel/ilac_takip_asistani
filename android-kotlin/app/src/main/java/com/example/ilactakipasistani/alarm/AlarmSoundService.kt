package com.example.ilactakipasistani.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.ilactakipasistani.R
import com.example.ilactakipasistani.data.MedicineStorage
import com.example.ilactakipasistani.model.MedicineItem
import com.example.ilactakipasistani.ui.GrandmaAlertActivity

/**
 * İlaç vakti geldiğinde bildirimi gösterir ve kullanıcı "İçtim / İçilmedi / Ertele"
 * butonlarından birine basana kadar alarm sesini döngüde çalar.
 */
class AlarmSoundService : Service() {

    private var mediaPlayer: MediaPlayer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val medId = intent?.getStringExtra(AlarmHelper.EXTRA_MEDICINE_ID)
        val med = medId?.let { MedicineStorage.findById(this, it) }
        if (med == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val time = intent?.getStringExtra(AlarmHelper.EXTRA_TIME)
            ?: AlarmHelper.nextTime(med.scheduleTimes)
        val notificationId = AlarmHelper.notificationId(med.id, time)

        ensureChannel()
        val notification = buildNotification(this, med, time)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(notificationId, notification)
        }

        startLoopingSound()
        return START_NOT_STICKY
    }

    private fun startLoopingSound() {
        if (mediaPlayer?.isPlaying == true) return
        try {
            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.setStreamVolume(
                AudioManager.STREAM_ALARM,
                audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM),
                0
            )
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@AlarmSoundService, alarmUri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) {
            // Ses dosyası çalınamazsa bildirim yine de gösterilmiş olur.
        }
    }

    override fun onDestroy() {
        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
                player.release()
            } catch (_: Exception) {
                // yoksay
            }
        }
        mediaPlayer = null
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "İlaç Hatırlatmaları (Sesli)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "İlaç saati geldiğinde kutu fotoğrafı ile bildirim gösterir ve sesli uyarı verir."
                setSound(null, null) // Sesi MediaPlayer döngüde çalar
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "ilac_alarm_channel_v2"

        fun start(context: Context, medicineId: String, time: String) {
            val intent = Intent(context, AlarmSoundService::class.java).apply {
                putExtra(AlarmHelper.EXTRA_MEDICINE_ID, medicineId)
                putExtra(AlarmHelper.EXTRA_TIME, time)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AlarmSoundService::class.java))
        }

        fun buildNotification(context: Context, med: MedicineItem, time: String): Notification {
            val openIntent = Intent(context, GrandmaAlertActivity::class.java).apply {
                putExtra(AlarmHelper.EXTRA_MEDICINE_ID, med.id)
                putExtra(AlarmHelper.EXTRA_TIME, time)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentPending = PendingIntent.getActivity(
                context,
                AlarmHelper.notificationId(med.id, time),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val noteSuffix = if (med.note.isNotBlank()) " • ${med.note}" else ""

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_pill)
                .setContentTitle("İlaç Vakti: ${med.name}")
                .setContentText("Saat $time • ${med.dose}$noteSuffix")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(contentPending)
                .setFullScreenIntent(contentPending, true)

            val photoBitmap = MedicineStorage.decodeScaledBitmap(med.photoPath, maxSize = 800)
            if (photoBitmap != null) {
                builder.setLargeIcon(photoBitmap)
                builder.setStyle(
                    NotificationCompat.BigPictureStyle()
                        .bigPicture(photoBitmap)
                        .setSummaryText("${med.name} • Saat $time • ${med.dose}")
                )
            }
            return builder.build()
        }
    }
}
