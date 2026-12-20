package com.example.ilactakipasistani.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.ilactakipasistani.R
import com.example.ilactakipasistani.alarm.AlarmHelper
import com.example.ilactakipasistani.data.MedicineStorage
import com.example.ilactakipasistani.model.MedicineItem
import com.example.ilactakipasistani.network.ApiClient
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

class AddMedicineActivity : AppCompatActivity() {

    private lateinit var ivPreview: ImageView
    private lateinit var tvOcrResult: TextView
    private lateinit var etMedicineName: EditText
    private lateinit var tvSelectedTime: TextView
    private lateinit var etDose: EditText
    private lateinit var etNote: EditText

    private var savedPhotoFile: File? = null
    private var pendingCameraFile: File? = null
    private var pendingCameraUri: Uri? = null
    private var selectedHour = 8
    private var selectedMinute = 0
    private var detectedColorName = "Bilinmiyor"
    private var detectedColorHex = "#CCCCCC"
    private var serverFileName = ""

    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val cameraLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success && pendingCameraFile != null) {
            savedPhotoFile = pendingCameraFile
            showPhotoPreview(pendingCameraFile!!.absolutePath)
            runOcrOnPhoto()
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCamera()
        } else {
            Toast.makeText(this, "Kamera izni verilmedi.", Toast.LENGTH_SHORT).show()
        }
    }

    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val fileName = "med_${System.currentTimeMillis()}.jpg"
            val copied = MedicineStorage.savePhotoFromUri(this, uri, fileName)
            savedPhotoFile = copied
            showPhotoPreview(copied.absolutePath)
            runOcrOnPhoto()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_medicine)

        ivPreview = findViewById(R.id.ivPreview)
        tvOcrResult = findViewById(R.id.tvOcrResult)
        etMedicineName = findViewById(R.id.etMedicineName)
        tvSelectedTime = findViewById(R.id.tvSelectedTime)
        etDose = findViewById(R.id.etDose)
        etNote = findViewById(R.id.etNote)

        val btnTakePhoto: Button = findViewById(R.id.btnTakePhoto)
        val btnPickGallery: Button = findViewById(R.id.btnPickGallery)
        val btnAnalyzeOcr: Button = findViewById(R.id.btnAnalyzeOcr)
        val btnPickTime: Button = findViewById(R.id.btnPickTime)
        val btnSaveMedicine: Button = findViewById(R.id.btnSaveMedicine)

        btnTakePhoto.setOnClickListener {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                launchCamera()
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }

        btnPickGallery.setOnClickListener {
            galleryLauncher.launch("image/*")
        }

        btnAnalyzeOcr.setOnClickListener {
            runOcrOnPhoto()
        }

        btnPickTime.setOnClickListener {
            TimePickerDialog(
                this,
                { _, hour, minute ->
                    selectedHour = hour
                    selectedMinute = minute
                    tvSelectedTime.text = "Saat: ${formatTime(hour, minute)}"
                },
                selectedHour,
                selectedMinute,
                true
            ).show()
        }

        btnSaveMedicine.setOnClickListener {
            saveMedicine()
        }
    }

    private fun launchCamera() {
        val dir = File(filesDir, "photos").apply { mkdirs() }
        val photoFile = File(dir, "med_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            photoFile
        )
        pendingCameraFile = photoFile
        pendingCameraUri = uri
        cameraLauncher.launch(uri)
    }

    private fun showPhotoPreview(path: String) {
        val bmp = MedicineStorage.decodeScaledBitmap(path, maxSize = 900)
        if (bmp != null) {
            ivPreview.setImageBitmap(bmp)
        }
    }

    private fun runOcrOnPhoto() {
        val file = savedPhotoFile
        if (file == null || !file.exists()) {
            Toast.makeText(this, "Önce ilaç kutusunun fotoğrafını çekin veya seçin.", Toast.LENGTH_SHORT).show()
            return
        }

        val savedUrl = MedicineStorage.getServerUrl(this)
        tvOcrResult.text = "Python OpenCV + OCR görüntüyü işliyor..."

        ioExecutor.execute {
            var baseUrl = savedUrl
            var result = ApiClient.analyzeBox(baseUrl, file)
            if (!result.success) {
                // Sunucu adresi değişmiş olabilir; bilinen adresleri otomatik dene.
                val workingUrl = ApiClient.discoverBaseUrl(savedUrl)
                if (workingUrl != null) {
                    MedicineStorage.setServerUrl(this, workingUrl)
                    baseUrl = workingUrl
                    result = ApiClient.analyzeBox(baseUrl, file)
                }
            }
            runOnUiThread {
                if (result.success) {
                    detectedColorName = result.colorName
                    detectedColorHex = result.colorHex
                    serverFileName = result.serverFileName
                    if (result.medicineName.isNotBlank()) {
                        etMedicineName.setText(result.medicineName)
                    }
                    val pct = (result.confidence * 100).toInt()
                    tvOcrResult.text =
                        "Okunan İlaç: ${result.medicineName} (%$pct güven) • Kutu Rengi: ${result.colorName}"
                } else {
                    tvOcrResult.text =
                        "Sunucuya ulaşılamadı (${result.errorMessage}). İnternet bağlantınızı kontrol edin veya adı elle yazabilirsiniz."
                }
            }
        }
    }

    private fun saveMedicine() {
        val name = etMedicineName.text.toString().trim().uppercase(Locale.getDefault())
        if (name.isEmpty()) {
            Toast.makeText(this, "Lütfen ilaç adını girin veya OCR ile okutun.", Toast.LENGTH_SHORT).show()
            return
        }

        val timeText = formatTime(selectedHour, selectedMinute)
        val item = MedicineItem(
            id = UUID.randomUUID().toString().take(8),
            name = name,
            time = timeText,
            dose = etDose.text.toString().trim().ifEmpty { "1 Adet" },
            note = etNote.text.toString().trim(),
            photoPath = savedPhotoFile?.absolutePath ?: "",
            colorName = detectedColorName,
            colorHex = detectedColorHex,
            serverFileName = serverFileName,
            lastStatus = "Kuruldu"
        )

        MedicineStorage.addOrUpdate(this, item)
        AlarmHelper.scheduleDailyAlarm(this, item)

        val savedUrl = MedicineStorage.getServerUrl(this)
        ioExecutor.execute {
            if (!ApiClient.registerMedicine(savedUrl, item)) {
                val workingUrl = ApiClient.discoverBaseUrl(savedUrl)
                if (workingUrl != null) {
                    MedicineStorage.setServerUrl(this, workingUrl)
                    ApiClient.registerMedicine(workingUrl, item)
                }
            }
        }

        Toast.makeText(this, "${item.name} saat $timeText için kaydedildi!", Toast.LENGTH_LONG).show()
        finish()
    }

    private fun formatTime(hour: Int, minute: Int): String {
        return String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
    }
}
