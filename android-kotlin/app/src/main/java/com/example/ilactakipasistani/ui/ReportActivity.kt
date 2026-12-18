package com.example.ilactakipasistani.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.ilactakipasistani.R
import com.example.ilactakipasistani.data.MedicineStorage
import com.example.ilactakipasistani.network.ApiClient
import com.example.ilactakipasistani.network.UsageLog
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class ReportActivity : AppCompatActivity() {

    private lateinit var tvReportStatus: TextView
    private lateinit var llReportContent: LinearLayout
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private data class MedicineSummary(
        val name: String,
        var planned: Int = 0,
        var taken: Int = 0,
        var missed: Int = 0,
        var postponed: Int = 0
    ) {
        val rate: Int
            get() = if (planned == 0) 0 else (taken * 100.0 / planned).roundToInt()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_report)

        tvReportStatus = findViewById(R.id.tvReportStatus)
        llReportContent = findViewById(R.id.llReportContent)
        val btnBack: Button = findViewById(R.id.btnBackReport)
        btnBack.setOnClickListener { finish() }

        loadReport()
    }

    private fun loadReport() {
        tvReportStatus.text = "Python sunucusundan kullanım kayıtları alınıyor..."
        ioExecutor.execute {
            val savedUrl = MedicineStorage.getServerUrl(this)
            val workingUrl = ApiClient.discoverBaseUrl(savedUrl)
            if (workingUrl == null) {
                runOnUiThread {
                    tvReportStatus.text =
                        "Sunucuya ulaşılamadı. Flask API'nin açık olduğundan emin olun."
                }
                return@execute
            }
            MedicineStorage.setServerUrl(this, workingUrl)
            val logs = ApiClient.fetchLogs(workingUrl)
            runOnUiThread {
                if (logs == null) {
                    tvReportStatus.text = "Rapor alınamadı: $workingUrl"
                } else {
                    renderReport(logs)
                }
            }
        }
    }

    private fun renderReport(allLogs: List<UsageLog>) {
        llReportContent.removeAllViews()

        val today = LocalDate.now()
        val startDate = today.minusDays(6)
        val formatter = DateTimeFormatter.ISO_LOCAL_DATE

        val weekLogs = allLogs.filter { log ->
            try {
                val date = LocalDate.parse(log.date, formatter)
                !date.isBefore(startDate) && !date.isAfter(today)
            } catch (_: Exception) {
                false
            }
        }

        if (weekLogs.isEmpty()) {
            tvReportStatus.text = "Son 7 gün (${startDate.format(turkishFormatter())} - ${today.format(turkishFormatter())})"
            addInfoText("Bu dönemde kullanım kaydı bulunamadı.\nİlaç ekleyip 'İçtim / İçilmedi' seçeneğini işaretledikçe rapor burada oluşur.")
            return
        }

        tvReportStatus.text =
            "Son 7 gün: ${startDate.format(turkishFormatter())} - ${today.format(turkishFormatter())}  •  ${weekLogs.size} kayıt"

        val summaries = sortedMapOf<String, MedicineSummary>()
        for (log in weekLogs) {
            val summary = summaries.getOrPut(log.medicineName) { MedicineSummary(log.medicineName) }
            summary.planned += 1
            when (log.status) {
                "icildi" -> summary.taken += 1
                "icilmedi" -> summary.missed += 1
                "ertelendi" -> summary.postponed += 1
            }
        }

        addSectionTitle("İlaç Bazında Kullanım Oranları")
        for (summary in summaries.values) {
            addMedicineCard(summary)
        }

        addSectionTitle("Rapor Cümleleri")
        var problemCount = 0
        for (log in weekLogs.sortedWith(compareBy({ it.date }, { it.medicineName }))) {
            if (log.status != "icilmedi" && log.status != "ertelendi") continue
            val date = try {
                LocalDate.parse(log.date, formatter)
            } catch (_: Exception) {
                continue
            }
            val gun = turkishDayName(date.dayOfWeek)
            val tarih = date.format(turkishFormatter())
            val cumle = if (log.status == "icilmedi") {
                "$gun günü ($tarih) ${log.medicineName} ilacı kullanılmadı."
            } else {
                "$gun günü ($tarih) ${log.medicineName} ilacı ertelendi."
            }
            addInfoText("• $cumle")
            problemCount += 1
        }
        if (problemCount == 0) {
            addInfoText("• Bu hafta tüm ilaçlar zamanında kullanıldı.")
        }

        addSectionTitle("Haftalık Özet Cümleleri")
        for (summary in summaries.values) {
            var cumle = "${summary.name} ilacı bu hafta ${summary.taken}/${summary.planned} kez kullanıldı (kullanım oranı %${summary.rate})."
            if (summary.missed > 0) cumle += " ${summary.missed} kez kullanılmadı."
            if (summary.postponed > 0) cumle += " ${summary.postponed} kez ertelendi."
            addInfoText("• $cumle")
        }
    }

    private fun addMedicineCard(summary: MedicineSummary) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        val title = TextView(this).apply {
            text = "${summary.name}  •  %${summary.rate} (${summary.taken}/${summary.planned} gün)"
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_dark))
        }
        card.addView(title)

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = summary.rate
            progressTintList = ColorStateList.valueOf(
                when {
                    summary.rate >= 80 -> Color.parseColor("#2E7D32")
                    summary.rate >= 50 -> Color.parseColor("#EF6C00")
                    else -> Color.parseColor("#C62828")
                }
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        card.addView(progress)

        val detail = TextView(this).apply {
            text = "İçildi: ${summary.taken}   •   İçilmedi: ${summary.missed}   •   Ertelendi: ${summary.postponed}"
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        card.addView(detail)

        llReportContent.addView(card)
    }

    private fun addSectionTitle(title: String) {
        val tv = TextView(this).apply {
            text = title
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_dark))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }
        llReportContent.addView(tv)
    }

    private fun addInfoText(text: String) {
        val tv = TextView(this).apply {
            this.text = text
            textSize = 14f
            gravity = Gravity.START
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_dark))
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        llReportContent.addView(tv)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun turkishFormatter(): DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    private fun turkishDayName(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "Pazartesi"
        DayOfWeek.TUESDAY -> "Salı"
        DayOfWeek.WEDNESDAY -> "Çarşamba"
        DayOfWeek.THURSDAY -> "Perşembe"
        DayOfWeek.FRIDAY -> "Cuma"
        DayOfWeek.SATURDAY -> "Cumartesi"
        DayOfWeek.SUNDAY -> "Pazar"
    }
}
