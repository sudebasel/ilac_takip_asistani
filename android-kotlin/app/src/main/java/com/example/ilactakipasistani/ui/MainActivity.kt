package com.example.ilactakipasistani.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.ilactakipasistani.R
import com.example.ilactakipasistani.alarm.AlarmHelper
import com.example.ilactakipasistani.data.MedicineStorage
import com.example.ilactakipasistani.network.ApiClient
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var tvConnectionStatus: TextView
    private lateinit var tvEmptyState: TextView
    private lateinit var rvMedicines: RecyclerView
    private lateinit var adapter: MedicineAdapter
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var isCheckingConnection = false

    private val connectionRetryRunnable = object : Runnable {
        override fun run() {
            autoConnectToServer()
        }
    }

    private val requestNotificationPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvConnectionStatus = findViewById(R.id.tvConnectionStatus)
        tvEmptyState = findViewById(R.id.tvEmptyState)
        rvMedicines = findViewById(R.id.rvMedicines)

        val btnAddMedicine: Button = findViewById(R.id.btnAddMedicine)
        val btnWeeklyReport: Button = findViewById(R.id.btnWeeklyReport)

        adapter = MedicineAdapter(
            items = emptyList(),
            onOpenGrandma = { med ->
                val intent = Intent(this, GrandmaAlertActivity::class.java)
                intent.putExtra(AlarmHelper.EXTRA_MEDICINE_ID, med.id)
                startActivity(intent)
            },
            onTestAlarm = { med ->
                AlarmHelper.scheduleTestInSeconds(this, med, seconds = 5)
                Toast.makeText(
                    this,
                    "${med.name} için 5 saniye içinde fotoğraflı bildirim gelecek!",
                    Toast.LENGTH_LONG
                ).show()
            },
            onDelete = { med ->
                AlarmHelper.cancelAlarm(this, med.id)
                MedicineStorage.deleteById(this, med.id)
                refreshList()
            }
        )

        rvMedicines.layoutManager = LinearLayoutManager(this)
        rvMedicines.adapter = adapter

        btnAddMedicine.setOnClickListener {
            startActivity(Intent(this, AddMedicineActivity::class.java))
        }

        btnWeeklyReport.setOnClickListener {
            startActivity(Intent(this, ReportActivity::class.java))
        }

        askNotificationPermissionIfNeeded()
        askExactAlarmPermissionIfNeeded()
        rescheduleSavedMedicineAlarms()
        autoConnectToServer()
    }

    private fun rescheduleSavedMedicineAlarms() {
        // Uygulama yeniden açıldığında / cihaz yeniden başladığında alarmlar kaybolmasın.
        MedicineStorage.getMedicines(this).forEach { med ->
            AlarmHelper.scheduleDailyAlarm(this, med)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshList()
        // Ekrana her dönüldüğünde bağlantıyı tazele; kopmuşsa otomatik yeniden dene.
        mainHandler.removeCallbacks(connectionRetryRunnable)
        mainHandler.post(connectionRetryRunnable)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(connectionRetryRunnable)
        super.onDestroy()
    }

    private fun refreshList() {
        val list = MedicineStorage.getMedicines(this)
        adapter.updateData(list)
        tvEmptyState.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun autoConnectToServer() {
        if (isCheckingConnection) return
        isCheckingConnection = true
        tvConnectionStatus.text = "Python sunucusuna bağlanılıyor..."

        ioExecutor.execute {
            val workingUrl = ApiClient.discoverBaseUrl(MedicineStorage.getServerUrl(this))
            runOnUiThread {
                isCheckingConnection = false
                if (workingUrl != null) {
                    MedicineStorage.setServerUrl(this, workingUrl)
                    tvConnectionStatus.text =
                        "Bağlantı BAŞARILI: $workingUrl (Python OpenCV API aktif)"
                    mainHandler.removeCallbacks(connectionRetryRunnable)
                } else {
                    tvConnectionStatus.text =
                        "Sunucu bulunamadı, otomatik tekrar deneniyor... (Flask açık mı?)"
                    mainHandler.postDelayed(connectionRetryRunnable, 3000)
                }
            }
        }
    }

    private fun askNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotificationPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun askExactAlarmPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!alarmManager.canScheduleExactAlarms()) {
                try {
                    val intent = Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                } catch (_: Exception) {
                    // Ayar ekranı açılamazsa AlarmHelper'daki yaklaşık alarm yedeği kullanılır.
                }
            }
        }
    }
}
