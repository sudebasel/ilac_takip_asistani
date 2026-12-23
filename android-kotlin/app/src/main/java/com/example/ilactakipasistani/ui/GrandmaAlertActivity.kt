package com.example.ilactakipasistani.ui

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.ilactakipasistani.R
import com.example.ilactakipasistani.alarm.AlarmHelper
import com.example.ilactakipasistani.alarm.AlarmSoundService
import com.example.ilactakipasistani.data.LocalLogStore
import com.example.ilactakipasistani.data.MedicineStorage
import com.example.ilactakipasistani.model.MedicineItem
import com.example.ilactakipasistani.network.ApiClient
import java.util.Locale
import java.util.concurrent.Executors

class GrandmaAlertActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private var medicine: MedicineItem? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val ioExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_grandma_alert)

        val medId = intent.getStringExtra(AlarmHelper.EXTRA_MEDICINE_ID)
        medicine = medId?.let { MedicineStorage.findById(this, it) }

        val med = medicine
        if (med == null) {
            Toast.makeText(this, "İlaç bilgisi bulunamadı.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val doseTime = intent.getStringExtra(AlarmHelper.EXTRA_TIME)
            ?.takeIf { it.isNotBlank() }
            ?: AlarmHelper.nextTime(med.scheduleTimes)

        val tvName: TextView = findViewById(R.id.tvGrandmaMedicineName)
        val tvInfo: TextView = findViewById(R.id.tvGrandmaInfo)
        val ivPhoto: ImageView = findViewById(R.id.ivGrandmaPhoto)
        val btnSpeakAgain: Button = findViewById(R.id.btnSpeakAgain)
        val btnTaken: Button = findViewById(R.id.btnTaken)
        val btnSnooze: Button = findViewById(R.id.btnSnooze)
        val btnMissed: Button = findViewById(R.id.btnMissed)

        tvName.text = med.name
        val noteSuffix = if (med.note.isNotBlank()) " • ${med.note}" else ""
        tvInfo.text = "Saat $doseTime • ${med.dose}$noteSuffix"

        val bmp = MedicineStorage.decodeScaledBitmap(med.photoPath, maxSize = 1000)
        if (bmp != null) {
            ivPhoto.setImageBitmap(bmp)
        } else {
            ivPhoto.setImageResource(R.drawable.ic_launcher_pill)
        }

        tts = TextToSpeech(this, this)

        btnSpeakAgain.setOnClickListener { speakReminder(med) }

        btnTaken.setOnClickListener {
            AlarmSoundService.stop(this)
            recordStatus(med, doseTime, statusApi = "icildi", statusUi = "İçildi")
            Toast.makeText(this, "Harika! ${med.name} ($doseTime) içildi olarak kaydedildi.", Toast.LENGTH_LONG).show()
            finish()
        }

        btnSnooze.setOnClickListener {
            AlarmSoundService.stop(this)
            recordStatus(med, doseTime, statusApi = "ertelendi", statusUi = "15 Dk Ertelendi")
            AlarmHelper.scheduleTestInSeconds(this, med, doseTime, seconds = 15 * 60)
            Toast.makeText(this, "15 dakika sonra tekrar hatırlatılacak.", Toast.LENGTH_LONG).show()
            finish()
        }

        btnMissed.setOnClickListener {
            AlarmSoundService.stop(this)
            recordStatus(med, doseTime, statusApi = "icilmedi", statusUi = "İçilmedi")
            Toast.makeText(this, "${med.name} ($doseTime) içilmedi olarak raporlandı.", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val langResult = tts?.setLanguage(Locale.forLanguageTag("tr-TR"))
            ttsReady = langResult != TextToSpeech.LANG_MISSING_DATA &&
                langResult != TextToSpeech.LANG_NOT_SUPPORTED
            medicine?.let { speakReminder(it) }
        }
    }

    private fun speakReminder(med: MedicineItem) {
        if (!ttsReady) return
        val message = "${med.name} ilacını içme zamanı. Doz: ${med.dose}."
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "ilac_uyari")
    }

    private fun recordStatus(
        med: MedicineItem,
        doseTime: String,
        statusApi: String,
        statusUi: String
    ) {
        MedicineStorage.updateStatus(this, med.id, statusUi)
        // Kayıt önce cihaza yazılır; böylece sunucuya ulaşılamasa bile raporda görünür.
        val entry = LocalLogStore.addLog(this, med.name, doseTime, statusApi)
        val savedUrl = MedicineStorage.getServerUrl(this)
        ioExecutor.execute {
            val sent = ApiClient.sendLog(
                savedUrl,
                entry.medicineName,
                entry.plannedTime,
                entry.status,
                entry.date
            )
            if (sent) {
                LocalLogStore.markUploaded(this, listOf(entry))
            } else {
                val workingUrl = ApiClient.discoverBaseUrl(savedUrl)
                if (workingUrl != null) {
                    MedicineStorage.setServerUrl(this, workingUrl)
                    LocalLogStore.syncPendingLogs(this, workingUrl)
                }
            }
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
