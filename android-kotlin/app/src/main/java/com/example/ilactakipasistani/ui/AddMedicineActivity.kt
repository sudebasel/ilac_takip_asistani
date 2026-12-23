package com.example.ilactakipasistani.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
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
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

class AddMedicineActivity : AppCompatActivity() {

    private lateinit var ivPreview: ImageView
    private lateinit var tvOcrResult: TextView
    private lateinit var etMedicineName: EditText
    private lateinit var chipGroupTimes: ChipGroup
    private lateinit var etDose: EditText
    private lateinit var etNote: EditText
    private lateinit var btnTakePhoto: Button
    private lateinit var btnPickGallery: Button

    private var isAnalyzing = false
    @Volatile
    private var isWarmingUp = false
    private var savedPhotoFile: File? = null
    private var pendingCameraFile: File? = null
    private var pendingCameraUri: Uri? = null
    private val selectedTimes = mutableListOf("08:00")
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
        chipGroupTimes = findViewById(R.id.chipGroupTimes)
        etDose = findViewById(R.id.etDose)
        etNote = findViewById(R.id.etNote)

        btnTakePhoto = findViewById(R.id.btnTakePhoto)
        btnPickGallery = findViewById(R.id.btnPickGallery)
        val btnBackAdd: ImageButton = findViewById(R.id.btnBackAdd)
        val btnAddTime: Button = findViewById(R.id.btnAddTime)
        val btnSaveMedicine: Button = findViewById(R.id.btnSaveMedicine)

        btnBackAdd.setOnClickListener { finish() }
        renderTimeChips()
        warmUpServer()

        btnTakePhoto.setOnClickListener {
            if (isAnalyzing) return@setOnClickListener
            warmUpServer()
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
            if (isAnalyzing) return@setOnClickListener
            warmUpServer()
            galleryLauncher.launch("image/*")
        }

        btnAddTime.setOnClickListener {
            val seedMinutes = suggestedPickerMinutes()
            TimePickerDialog(
                this,
                { _, hour, minute ->
                    addSelectedTime(formatTime(hour, minute))
                },
                seedMinutes / 60,
                seedMinutes % 60,
                true
            ).show()
        }

        btnSaveMedicine.setOnClickListener {
            saveMedicine()
        }
    }

    private fun suggestedPickerMinutes(): Int {
        if (selectedTimes.isEmpty()) return 8 * 60
        val first = "08:00"
        if (selectedTimes.size == 1 && selectedTimes.first() == first) return 20 * 60
        val last = AlarmHelper.minutesOfDay(selectedTimes.maxOrNull() ?: first) ?: (8 * 60)
        return (last + 4 * 60) % (24 * 60)
    }

    private fun addSelectedTime(time: String) {
        if (selectedTimes.contains(time)) {
            Toast.makeText(this, "$time zaten ekli.", Toast.LENGTH_SHORT).show()
            return
        }
        selectedTimes.add(time)
        renderTimeChips()
    }

    private fun renderTimeChips() {
        chipGroupTimes.removeAllViews()
        val bg = ContextCompat.getColor(this, R.color.primary_soft)
        val stroke = ContextCompat.getColor(this, R.color.primary_navy)
        val textColor = ContextCompat.getColor(this, R.color.primary_dark)
        selectedTimes.distinct().sorted().forEach { time ->
            val chip = Chip(this).apply {
                text = time
                textSize = 15f
                isCheckable = false
                isClickable = true
                chipBackgroundColor = ColorStateList.valueOf(bg)
                chipStrokeColor = ColorStateList.valueOf(stroke)
                chipStrokeWidth = resources.displayMetrics.density
                setTextColor(textColor)
                isCloseIconVisible = true
                setCloseIconResource(R.drawable.ic_close)
                closeIconTint = ColorStateList.valueOf(stroke)
                setOnCloseIconClickListener {
                    if (selectedTimes.size <= 1) {
                        Toast.makeText(
                            this@AddMedicineActivity,
                            "En az bir hatırlatma saati kalmalı.",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        selectedTimes.remove(time)
                        renderTimeChips()
                    }
                }
            }
            chipGroupTimes.addView(chip)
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

    private fun setAnalyzingUi(busy: Boolean) {
        btnTakePhoto.isEnabled = !busy
        btnPickGallery.isEnabled = !busy
        btnTakePhoto.alpha = if (busy) 0.65f else 1f
        btnPickGallery.alpha = if (busy) 0.65f else 1f
        btnTakePhoto.text = if (busy) "İlaç Adı Okunuyor..." else "İlaç Kutusunu Tara"
    }

    private fun warmUpServer() {
        if (isWarmingUp) return
        isWarmingUp = true
        val savedUrl = MedicineStorage.getServerUrl(this)
        val appContext = applicationContext
        Thread {
            try {
                val workingUrl = ApiClient.discoverBaseUrl(savedUrl)
                if (workingUrl != null) {
                    MedicineStorage.setServerUrl(appContext, workingUrl)
                }
            } finally {
                isWarmingUp = false
            }
        }.start()
    }

    private fun runOcrOnPhoto() {
        val file = savedPhotoFile
        if (file == null || !file.exists()) {
            Toast.makeText(this, "Önce ilaç kutusunun fotoğrafını çekin veya galeriden seçin.", Toast.LENGTH_SHORT).show()
            return
        }
        if (isAnalyzing) return
        isAnalyzing = true
        setAnalyzingUi(true)

        val savedUrl = MedicineStorage.getServerUrl(this)
        tvOcrResult.text = "İlaç adı okunuyor, lütfen bekleyin..."

        ioExecutor.execute {
            val uploadFile = MedicineStorage.createUploadImage(applicationContext, file.absolutePath) ?: file
            try {
                var baseUrl = savedUrl
                var result = ApiClient.analyzeBox(baseUrl, uploadFile)
                if (!result.success) {
                    val workingUrl = ApiClient.discoverBaseUrl(savedUrl)
                    if (workingUrl != null) {
                        MedicineStorage.setServerUrl(this, workingUrl)
                        baseUrl = workingUrl
                        result = ApiClient.analyzeBox(baseUrl, uploadFile)
                    }
                }
                runOnUiThread {
                    isAnalyzing = false
                    setAnalyzingUi(false)
                    if (result.success) {
                        detectedColorName = result.colorName
                        detectedColorHex = result.colorHex
                        serverFileName = result.serverFileName
                        val readName = result.medicineName.trim()
                        if (readName.isNotBlank()) {
                            etMedicineName.setText(readName)
                            val pct = (result.confidence * 100).toInt()
                            tvOcrResult.text =
                                "İlaç adı okundu: $readName\nOkuma doğruluğu: %$pct • Kutu rengi: ${result.colorName}"
                        } else {
                            tvOcrResult.text =
                                "İlaç adı net okunamadı. Adı yukarıdaki alana elle yazabilirsiniz.\nKutu rengi: ${result.colorName}"
                        }
                    } else {
                        tvOcrResult.text =
                            "İlaç adı okunamadı. İnternet bağlantınızı kontrol edip tekrar deneyin veya adı elle yazın."
                    }
                }
            } finally {
                if (uploadFile != file) uploadFile.delete()
            }
        }
    }

    private fun saveMedicine() {
        if (isAnalyzing) {
            Toast.makeText(this, "İlaç adı okunuyor, lütfen bekleyin.", Toast.LENGTH_SHORT).show()
            return
        }
        val name = etMedicineName.text.toString().trim().uppercase(Locale.getDefault())
        if (name.isEmpty()) {
            Toast.makeText(this, "Lütfen ilaç adını girin veya ilaç kutusunu tarayın.", Toast.LENGTH_SHORT).show()
            return
        }

        val times = selectedTimes.distinct().sorted()
        if (times.isEmpty()) {
            Toast.makeText(this, "En az bir hatırlatma saati ekleyin.", Toast.LENGTH_SHORT).show()
            return
        }
        saveMedicineWithTimes(name, times)
    }

    private fun saveMedicineWithTimes(name: String, times: List<String>) {
        val timeText = times.joinToString(", ")
        val item = MedicineItem(
            id = UUID.randomUUID().toString().take(8),
            name = name,
            time = times.first(),
            dose = etDose.text.toString().trim().ifEmpty { "1 Adet" },
            note = etNote.text.toString().trim(),
            photoPath = savedPhotoFile?.absolutePath ?: "",
            colorName = detectedColorName,
            colorHex = detectedColorHex,
            serverFileName = serverFileName,
            lastStatus = "Kuruldu",
            times = times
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

        Toast.makeText(
            this,
            "${item.name} saat $timeText için kaydedildi!",
            Toast.LENGTH_LONG
        ).show()
        finish()
    }

    private fun formatTime(hour: Int, minute: Int): String {
        return String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
    }
}
