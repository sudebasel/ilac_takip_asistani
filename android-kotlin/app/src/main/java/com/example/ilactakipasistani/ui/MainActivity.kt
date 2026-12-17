package com.example.ilactakipasistani.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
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

    private lateinit var etServerUrl: EditText
    private lateinit var tvConnectionStatus: TextView
    private lateinit var tvEmptyState: TextView
    private lateinit var rvMedicines: RecyclerView
    private lateinit var adapter: MedicineAdapter
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val requestNotificationPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etServerUrl = findViewById(R.id.etServerUrl)
        tvConnectionStatus = findViewById(R.id.tvConnectionStatus)
        tvEmptyState = findViewById(R.id.tvEmptyState)
        rvMedicines = findViewById(R.id.rvMedicines)

        val btnTestConnection: Button = findViewById(R.id.btnTestConnection)
        val btnAddMedicine: Button = findViewById(R.id.btnAddMedicine)

        etServerUrl.setText(MedicineStorage.getServerUrl(this))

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

        btnTestConnection.setOnClickListener {
            val url = etServerUrl.text.toString().trim()
            MedicineStorage.setServerUrl(this, url)
            checkServerConnection(MedicineStorage.getServerUrl(this))
        }

        btnAddMedicine.setOnClickListener {
            MedicineStorage.setServerUrl(this, etServerUrl.text.toString())
            startActivity(Intent(this, AddMedicineActivity::class.java))
        }

        askNotificationPermissionIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    private fun refreshList() {
        val list = MedicineStorage.getMedicines(this)
        adapter.updateData(list)
        tvEmptyState.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun checkServerConnection(baseUrl: String) {
        tvConnectionStatus.text = "Sunucuya bağlanılıyor: $baseUrl ..."
        ioExecutor.execute {
            val ok = ApiClient.checkHealth(baseUrl)
            runOnUiThread {
                tvConnectionStatus.text = if (ok) {
                    "Bağlantı BAŞARILI: $baseUrl (Python OpenCV API aktif)"
                } else {
                    "Bağlanılamadı: $baseUrl — Jupyter'de Flask açık mı?"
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
}
