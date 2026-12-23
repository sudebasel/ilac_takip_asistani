package com.example.ilactakipasistani.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.ilactakipasistani.R
import com.example.ilactakipasistani.data.LocalLogStore
import com.example.ilactakipasistani.data.MedicineStorage
import com.example.ilactakipasistani.network.ApiClient
import com.example.ilactakipasistani.network.UsageLog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class ReportActivity : AppCompatActivity() {

    private enum class ReportMode { WEEKLY, MONTHLY }

    private enum class DayState { TAKEN, POSTPONED, MISSED, NONE }

    private lateinit var tvPeriodLabel: TextView
    private lateinit var tvReportStatus: TextView
    private lateinit var llReportContent: LinearLayout
    private lateinit var btnPrevPeriod: ImageButton
    private lateinit var btnNextPeriod: ImageButton
    private lateinit var btnShareReport: MaterialButton
    private lateinit var toggleReportMode: MaterialButtonToggleGroup

    private var mode = ReportMode.WEEKLY
    private var weekOffset = 0
    private var monthOffset = 0
    private var allLogs: List<UsageLog>? = null
    private var isLoading = false
    private var loadFailed = false
    private var isRendering = false
    private var isExporting = false
    private var sharePayload: ReportPdfInput? = null
    private var firstResume = true
    private var skipNextResumeReload = false

    private var calendarContainer: LinearLayout? = null
    private var dayDetailContainer: LinearLayout? = null
    private var calendarMonthShown: YearMonth? = null
    private var selectedCalendarDate: LocalDate? = null
    private var calendarPeriodLogs: List<ParsedLog> = emptyList()

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val trLocale = Locale.forLanguageTag("tr-TR")
    private val isoDate = DateTimeFormatter.ISO_LOCAL_DATE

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

    private data class ParsedLog(val log: UsageLog, val date: LocalDate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_report)

        tvPeriodLabel = findViewById(R.id.tvPeriodLabel)
        tvReportStatus = findViewById(R.id.tvReportStatus)
        llReportContent = findViewById(R.id.llReportContent)
        btnPrevPeriod = findViewById(R.id.btnPrevPeriod)
        btnNextPeriod = findViewById(R.id.btnNextPeriod)
        btnShareReport = findViewById(R.id.btnShareReport)
        toggleReportMode = findViewById(R.id.toggleReportMode)

        findViewById<ImageButton>(R.id.btnBackReport).setOnClickListener { finish() }

        toggleReportMode.check(R.id.btnModeWeekly)
        toggleReportMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || isRendering) return@addOnButtonCheckedListener
            val selectedMode =
                if (checkedId == R.id.btnModeMonthly) ReportMode.MONTHLY else ReportMode.WEEKLY
            if (selectedMode != mode) {
                mode = selectedMode
                renderCurrent()
            }
        }

        btnPrevPeriod.setOnClickListener { navigate(-1) }
        btnNextPeriod.setOnClickListener { navigate(1) }
        btnShareReport.setOnClickListener { shareCurrentReport() }
        updateShareButton()

        loadLogs()
    }

    override fun onResume() {
        super.onResume()
        if (firstResume) {
            firstResume = false
            return
        }
        if (skipNextResumeReload) {
            skipNextResumeReload = false
            return
        }
        // Ekrana geri dönüldüğünde (ör. yeni doz işaretlendikten sonra) raporu tazele.
        loadLogs()
    }

    private fun navigate(direction: Int) {
        when (mode) {
            ReportMode.WEEKLY -> weekOffset = (weekOffset - direction).coerceAtLeast(0)
            ReportMode.MONTHLY -> monthOffset = (monthOffset - direction).coerceAtLeast(0)
        }
        renderCurrent()
    }

    private fun loadLogs() {
        if (isLoading) return
        isLoading = true
        loadFailed = false

        // Cihazdaki kayıtlar anında gösterilir; sunucu erişilebilirse birleştirilir.
        val localLogs = LocalLogStore.toUsageLogs(this)
        val shownBefore = if (localLogs.isNotEmpty()) localLogs else null
        allLogs = shownBefore
        renderCurrent()

        ioExecutor.execute {
            val savedUrl = MedicineStorage.getServerUrl(this)
            val workingUrl = ApiClient.discoverBaseUrl(savedUrl)
            var serverLogs: List<UsageLog>? = null
            if (workingUrl != null) {
                MedicineStorage.setServerUrl(this, workingUrl)
                LocalLogStore.syncPendingLogs(this, workingUrl)
                serverLogs = ApiClient.fetchLogs(workingUrl)
            }

            // Sunucu kayıtları önce, cihaz kayıtları sonra: aynı doz için cihazdaki
            // en güncel işaret (ör. ertelendi → içildi) geçerli olur.
            val merged = mutableListOf<UsageLog>()
            serverLogs?.let { merged.addAll(it) }
            merged.addAll(LocalLogStore.toUsageLogs(this))

            runOnUiThread {
                isLoading = false
                val failedNow = serverLogs == null && merged.isEmpty()
                val changed = shownBefore != merged
                if (failedNow) {
                    loadFailed = true
                    allLogs = null
                } else {
                    loadFailed = false
                    allLogs = merged
                }
                if (changed || failedNow) {
                    renderCurrent()
                } else {
                    updateShareButton()
                }
            }
        }
    }

    private fun updateShareButton() {
        val enabled = sharePayload != null && !isExporting
        btnShareReport.isEnabled = enabled
        btnShareReport.alpha = if (enabled) 1f else 0.4f
    }

    private fun shareCurrentReport() {
        val payload = sharePayload ?: return
        if (isExporting) return
        isExporting = true
        updateShareButton()

        ioExecutor.execute {
            val file = ReportPdfExporter.export(this, payload)
            runOnUiThread {
                isExporting = false
                updateShareButton()
                if (file == null) {
                    Toast.makeText(
                        this,
                        "Rapor dosyası oluşturulamadı. Lütfen tekrar deneyin.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@runOnUiThread
                }
                try {
                    val shareIntent = ReportPdfExporter.createShareIntent(this, file, payload.periodLabel)
                    skipNextResumeReload = true
                    startActivity(Intent.createChooser(shareIntent, "Raporu Paylaş"))
                } catch (_: Exception) {
                    Toast.makeText(
                        this,
                        "Paylaşım ekranı açılamadı. Lütfen tekrar deneyin.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun renderCurrent() {
        isRendering = true
        llReportContent.removeAllViews()

        // Yeni dönem çizimi başlamadan önce paylaşım ve takvim referanslarını sıfırla.
        sharePayload = null
        calendarContainer = null
        dayDetailContainer = null
        calendarPeriodLogs = emptyList()
        calendarMonthShown = null

        when (mode) {
            ReportMode.WEEKLY -> {
                val monday = currentMonday()
                val start = monday.minusWeeks(weekOffset.toLong())
                val end = start.plusDays(6)
                tvPeriodLabel.text = weekRangeLabel(start, end)
                updateNavEnabled(weekOffset > 0)

                when {
                    isLoading && allLogs == null -> showLoading("Haftalık rapor oluşturuluyor...")
                    loadFailed -> showLoadError()
                    else -> renderWeekly(parseLogs(allLogs ?: emptyList()), start, end)
                }
            }

            ReportMode.MONTHLY -> {
                val ym = YearMonth.now().minusMonths(monthOffset.toLong())
                tvPeriodLabel.text = monthLabel(ym)
                updateNavEnabled(monthOffset > 0)

                when {
                    isLoading && allLogs == null -> showLoading("Aylık rapor oluşturuluyor...")
                    loadFailed -> showLoadError()
                    else -> renderMonthly(parseLogs(allLogs ?: emptyList()), ym)
                }
            }
        }
        updateShareButton()
        isRendering = false
    }

    private fun updateNavEnabled(canGoForward: Boolean) {
        btnNextPeriod.isEnabled = canGoForward
        btnNextPeriod.alpha = if (canGoForward) 1f else 0.35f
    }

    private fun showLoading(message: String) {
        tvReportStatus.text = ""
        val card = TextView(this).apply {
            text = message
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(20), dp(28), dp(20), dp(28))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        llReportContent.addView(card)
    }

    private fun showLoadError() {
        tvReportStatus.text = "Rapor şu anda oluşturulamadı"
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(20), dp(24), dp(20), dp(24))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val message = TextView(this).apply {
            text = "Rapor oluşturulamadı.\nİnternet bağlantınızı kontrol edip tekrar deneyin."
            textSize = 14f
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
        }
        card.addView(message)

        val retry = MaterialButton(this).apply {
            text = "Tekrar Dene"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this@ReportActivity, R.color.primary_navy)
            )
            cornerRadius = dp(12)
            setOnClickListener { loadLogs() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        card.addView(retry)
        llReportContent.addView(card)
    }

    /**
     * Sunucudaki kayıtları doz bazında birleştirir.
     * Aynı ilaç + gün + planlanan saat için birden fazla kayıt varsa (ör. ertelendi → içildi)
     * en son kayıt geçerli kabul edilir; böylece bir doz iki kez sayılmaz.
     */
    private fun parseLogs(logs: List<UsageLog>): List<ParsedLog> {
        val byDose = LinkedHashMap<String, ParsedLog>()
        for (log in logs) {
            val date = try {
                LocalDate.parse(log.date.trim(), isoDate)
            } catch (_: Exception) {
                continue
            }
            val name = log.medicineName.trim().uppercase(trLocale)
            if (name.isEmpty()) continue
            val time = log.plannedTime.trim()
            val status = log.status.trim().lowercase(Locale.ROOT)
            val key = "$name|$date|$time"
            byDose[key] = ParsedLog(
                log.copy(medicineName = name, plannedTime = time, status = status),
                date
            )
        }
        return byDose.values.toList()
    }

    private fun summarize(periodLogs: List<ParsedLog>): List<MedicineSummary> {
        val summaries = sortedMapOf<String, MedicineSummary>()
        for (item in periodLogs) {
            val summary = summaries.getOrPut(item.log.medicineName) {
                MedicineSummary(item.log.medicineName)
            }
            summary.planned += 1
            when (item.log.status) {
                "icildi" -> summary.taken += 1
                "icilmedi" -> summary.missed += 1
                "ertelendi" -> summary.postponed += 1
            }
        }
        return summaries.values.toList()
    }

    private fun renderWeekly(parsed: List<ParsedLog>, start: LocalDate, end: LocalDate) {
        val periodLogs = parsed
            .filter { !it.date.isBefore(start) && !it.date.isAfter(end) }
            .sortedWith(compareBy({ it.date }, { it.log.plannedTime }, { it.log.medicineName }))

        if (periodLogs.isEmpty()) {
            tvReportStatus.text = "Bu hafta için kullanım kaydı bulunamadı"
            addEmptyState(
                "Bu hafta için henüz kullanım kaydı yok.\n" +
                    "İlaç kullanımını “İçtim / İçilmedi” olarak işaretledikçe rapor burada oluşur."
            )
            return
        }

        tvReportStatus.text = "${periodLogs.size} doz kaydı"

        val taken = periodLogs.count { it.log.status == "icildi" }
        val missed = periodLogs.count { it.log.status == "icilmedi" }
        val postponed = periodLogs.count { it.log.status == "ertelendi" }

        sharePayload = ReportPdfInput(
            title = "Haftalık İlaç Kullanım Raporu",
            periodLabel = weekRangeLabel(start, end),
            doses = periodLogs.map { ReportDose(it.date, it.log.plannedTime, it.log.medicineName, it.log.status) }
        )

        addSummaryCard("Haftalık doz uyumu", periodLogs.size, taken, missed, postponed)

        val summaries = summarize(periodLogs)
        addSectionTitle("İlaç Bazında Kullanım")
        summaries.forEach { addMedicineCard(it) }

        val problems = periodLogs.filter {
            it.log.status == "icilmedi" || it.log.status == "ertelendi"
        }
        addSectionTitle("Dikkat Gerektiren Durumlar")
        if (problems.isEmpty()) {
            addInfoText("Bu hafta tüm dozlar zamanında kullanıldı.")
        } else {
            problems.take(12).forEach { item ->
                val gun = turkishDayName(item.date.dayOfWeek)
                val tarih = item.date.format(turkishFormatter())
                val saat = if (item.log.plannedTime.isNotBlank()) " saat ${item.log.plannedTime}" else ""
                val cumle = if (item.log.status == "icilmedi") {
                    "$gun günü ($tarih)$saat ${item.log.medicineName} dozu kullanılmadı."
                } else {
                    "$gun günü ($tarih)$saat ${item.log.medicineName} dozu ertelendi."
                }
                addInfoText("• $cumle")
            }
            if (problems.size > 12) {
                addInfoText("• +${problems.size - 12} kayıt daha")
            }
        }

        addSectionTitle("Haftalık Özet")
        summaries.forEach { summary ->
            var cumle = "${summary.name} ilacı bu hafta ${summary.planned} dozdan ${summary.taken} tanesinde " +
                "içildi (doz uyumu %${summary.rate})."
            if (summary.missed > 0) cumle += " ${summary.missed} doz içilmedi."
            if (summary.postponed > 0) cumle += " ${summary.postponed} doz ertelendi."
            addInfoText("• $cumle")
        }
    }

    private fun renderMonthly(parsed: List<ParsedLog>, ym: YearMonth) {
        val start = ym.atDay(1)
        val end = ym.atEndOfMonth()
        val periodLogs = parsed
            .filter { !it.date.isBefore(start) && !it.date.isAfter(end) }
            .sortedWith(compareBy({ it.date }, { it.log.plannedTime }, { it.log.medicineName }))

        if (periodLogs.isEmpty()) {
            tvReportStatus.text = "Bu ay için kullanım kaydı bulunamadı"
            addEmptyState(
                "${monthLabel(ym)} için henüz kullanım kaydı yok.\n" +
                    "İlaç kullanımını işaretledikçe aylık rapor burada oluşur."
            )
            return
        }

        tvReportStatus.text = "${periodLogs.size} doz kaydı"

        val taken = periodLogs.count { it.log.status == "icildi" }
        val missed = periodLogs.count { it.log.status == "icilmedi" }
        val postponed = periodLogs.count { it.log.status == "ertelendi" }

        sharePayload = ReportPdfInput(
            title = "Aylık İlaç Kullanım Raporu",
            periodLabel = monthLabel(ym),
            doses = periodLogs.map { ReportDose(it.date, it.log.plannedTime, it.log.medicineName, it.log.status) },
            calendarMonth = ym
        )

        addSummaryCard("Aylık doz uyumu", periodLogs.size, taken, missed, postponed)

        // --- Takvimli aylık görünüm ---
        calendarMonthShown = ym
        calendarPeriodLogs = periodLogs
        if (selectedCalendarDate == null || YearMonth.from(selectedCalendarDate) != ym) {
            selectedCalendarDate = defaultCalendarDate(ym, periodLogs)
        }

        addSectionTitle("Ayın Takvimi")
        addCalendarLegend()

        calendarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        llReportContent.addView(calendarContainer)

        dayDetailContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        llReportContent.addView(dayDetailContainer)
        renderCalendar()

        // --- Haftalık raporlara geçiş ---
        addSectionTitle("Haftalık Raporlar")
        addHint("Bir haftaya dokunarak o haftanın ayrıntılı raporunu görüntüleyin.")
        val currentMonday = currentMonday()
        var weekStart = start.with(DayOfWeek.MONDAY)
        var weekNo = 1
        while (!weekStart.isAfter(end) && !weekStart.isAfter(currentMonday)) {
            val weekEnd = weekStart.plusDays(6)
            val wLogs = periodLogs.filter { !it.date.isBefore(weekStart) && !it.date.isAfter(weekEnd) }
            val offset = ChronoUnit.WEEKS.between(weekStart, currentMonday).toInt()
            val targetWeekStart = weekStart
            addWeekRow(
                title = "${weekNo}. Hafta",
                range = shortRangeLabel(targetWeekStart, weekEnd),
                planned = wLogs.size,
                taken = wLogs.count { it.log.status == "icildi" },
                missed = wLogs.count { it.log.status == "icilmedi" },
                postponed = wLogs.count { it.log.status == "ertelendi" },
                onClick = {
                    weekOffset = offset
                    toggleReportMode.check(R.id.btnModeWeekly)
                }
            )
            weekStart = weekStart.plusWeeks(1)
            weekNo += 1
        }

        val summaries = summarize(periodLogs)
        addSectionTitle("İlaç Bazında Aylık Kullanım")
        summaries.forEach { addMedicineCard(it) }

        addSectionTitle("Aylık Özet")
        summaries.forEach { summary ->
            var cumle = "${summary.name} ilacı bu ay ${summary.planned} dozdan ${summary.taken} tanesinde " +
                "içildi (doz uyumu %${summary.rate})."
            if (summary.missed > 0) cumle += " ${summary.missed} doz içilmedi."
            if (summary.postponed > 0) cumle += " ${summary.postponed} doz ertelendi."
            addInfoText("• $cumle")
        }
    }

    // ---------------------------------------------------------------------
    // Takvimli aylık rapor
    // ---------------------------------------------------------------------

    private fun defaultCalendarDate(ym: YearMonth, logs: List<ParsedLog>): LocalDate {
        val today = LocalDate.now()
        val loggedDates = logs.map { it.date }.distinct().sorted()
        return when {
            YearMonth.from(today) == ym && today in loggedDates -> today
            loggedDates.isNotEmpty() -> loggedDates.last()
            YearMonth.from(today) == ym -> today
            else -> ym.atDay(1)
        }
    }

    private fun addCalendarLegend() {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val items = listOf(
            "İçildi" to Color.parseColor("#2F5D9C"),
            "Ertelendi" to Color.parseColor("#D9822B"),
            "İçilmedi" to Color.parseColor("#B8453C"),
            "Kayıt yok" to Color.parseColor("#D8D2C6")
        )
        items.forEachIndexed { index, (label, color) ->
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                }
                layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                    marginStart = if (index == 0) 0 else dp(10)
                    marginEnd = dp(4)
                }
            }
            row.addView(dot)
            row.addView(TextView(this).apply {
                text = label
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
            })
        }
        llReportContent.addView(row)
    }

    private fun renderCalendar() {
        val container = calendarContainer ?: return
        val detailContainer = dayDetailContainer ?: return
        val ym = calendarMonthShown ?: return
        container.removeAllViews()
        detailContainer.removeAllViews()

        val dosesByDate = calendarPeriodLogs.groupBy { it.date }

        // Hafta günleri başlığı (Pazartesi başlangıçlı)
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz").forEach { label ->
            headerRow.addView(TextView(this).apply {
                text = label
                textSize = 11f
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(2), 0, dp(2), dp(4))
                }
            })
        }
        container.addView(headerRow)

        val firstMonday = ym.atDay(1).with(DayOfWeek.MONDAY)
        val lastSunday = ym.atEndOfMonth().with(DayOfWeek.SUNDAY)
        var weekStart = firstMonday
        while (!weekStart.isAfter(lastSunday)) {
            val weekRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            for (dayIndex in 0 until 7) {
                val date = weekStart.plusDays(dayIndex.toLong())
                if (YearMonth.from(date) != ym) {
                    weekRow.addView(Space(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                            setMargins(dp(2), dp(2), dp(2), dp(2))
                        }
                    })
                    continue
                }
                val dayLogs = dosesByDate[date].orEmpty()
                val state = dayState(dayLogs)
                val isSelected = selectedCalendarDate == date
                val isToday = date == LocalDate.now()
                val cell = TextView(this).apply {
                    text = date.dayOfMonth.toString()
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setTextColor(dayTextColor(state))
                    setTypeface(typeface, if (isSelected || isToday) Typeface.BOLD else Typeface.NORMAL)
                    background = calendarCellDrawable(state, isSelected, isToday)
                    layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                        setMargins(dp(2), dp(2), dp(2), dp(2))
                    }
                    isClickable = true
                    isFocusable = true
                    contentDescription = "${date.dayOfMonth} ${monthNameOnly(date)}: ${dayStateDescription(state)}"
                    setOnClickListener {
                        selectedCalendarDate = date
                        renderCalendar()
                    }
                }
                weekRow.addView(cell)
            }
            container.addView(weekRow)
            weekStart = weekStart.plusWeeks(1)
        }

        val selected = selectedCalendarDate
        detailContainer.addView(buildDayDetailCard(selected, selected?.let { dosesByDate[it].orEmpty() }.orEmpty()))
    }

    private fun buildDayDetailCard(date: LocalDate?, logs: List<ParsedLog>): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(14), dp(12), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        if (date == null) {
            card.addView(TextView(this).apply {
                text = "Gün detayını görmek için takvimden bir güne dokunun."
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
            })
            return card
        }

        val titleFmt = DateTimeFormatter.ofPattern("d MMMM yyyy, EEEE", trLocale)
        val title = date.format(titleFmt).replaceFirstChar { it.titlecase(trLocale) }
        card.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTypeface(Typeface.create("serif", Typeface.BOLD))
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_dark))
        })

        if (logs.isEmpty()) {
            card.addView(TextView(this).apply {
                text = "Bu gün için ilaç kullanım kaydı yok."
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            })
            return card
        }

        card.addView(TextView(this).apply {
            text = "${logs.size} doz kaydı"
            textSize = 11.5f
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        })

        logs.sortedWith(compareBy({ it.log.plannedTime }, { it.log.medicineName })).forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            val timePrefix = if (item.log.plannedTime.isNotBlank()) "${item.log.plannedTime}  •  " else ""
            row.addView(TextView(this).apply {
                text = "$timePrefix${item.log.medicineName}"
                textSize = 13.5f
                setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_dark))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = statusLabel(item.log.status)
                textSize = 12.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(statusColor(item.log.status))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
            })
            card.addView(row)
        }
        return card
    }

    private fun dayState(logs: List<ParsedLog>): DayState {
        if (logs.isEmpty()) return DayState.NONE
        return when {
            logs.any { it.log.status == "icilmedi" } -> DayState.MISSED
            logs.any { it.log.status == "ertelendi" } -> DayState.POSTPONED
            logs.all { it.log.status == "icildi" } -> DayState.TAKEN
            else -> DayState.NONE
        }
    }

    private fun calendarCellDrawable(state: DayState, selected: Boolean, today: Boolean): GradientDrawable {
        val fill = when (state) {
            DayState.TAKEN -> Color.parseColor("#D7E2F5")
            DayState.POSTPONED -> Color.parseColor("#F7E0C2")
            DayState.MISSED -> Color.parseColor("#F3D0CC")
            DayState.NONE -> Color.parseColor("#F1ECE3")
        }
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(fill)
            when {
                selected -> setStroke(dp(2), ContextCompat.getColor(this@ReportActivity, R.color.primary_navy))
                today -> setStroke(dp(1), ContextCompat.getColor(this@ReportActivity, R.color.primary_navy))
            }
        }
    }

    private fun dayTextColor(state: DayState): Int = when (state) {
        DayState.TAKEN -> Color.parseColor("#1E3A6B")
        DayState.POSTPONED -> Color.parseColor("#8F4E0F")
        DayState.MISSED -> Color.parseColor("#8F2E28")
        DayState.NONE -> Color.parseColor("#857F74")
    }

    private fun statusLabel(status: String): String = when (status) {
        "icildi" -> "İçildi"
        "icilmedi" -> "İçilmedi"
        "ertelendi" -> "Ertelendi"
        else -> status
    }

    private fun statusColor(status: String): Int = when (status) {
        "icildi" -> Color.parseColor("#2F5D9C")
        "icilmedi" -> Color.parseColor("#B8453C")
        "ertelendi" -> Color.parseColor("#B36A1F")
        else -> Color.parseColor("#68717E")
    }

    private fun dayStateDescription(state: DayState): String = when (state) {
        DayState.TAKEN -> "tüm dozlar içildi"
        DayState.POSTPONED -> "ertelenen doz var"
        DayState.MISSED -> "içilmeyen doz var"
        DayState.NONE -> "kayıt yok"
    }

    private fun monthNameOnly(date: LocalDate): String {
        val month = date.format(DateTimeFormatter.ofPattern("MMMM", trLocale))
        return month.replaceFirstChar { it.titlecase(trLocale) }
    }

    // ---------------------------------------------------------------------
    // Ortak rapor bileşenleri
    // ---------------------------------------------------------------------

    private fun addSummaryCard(
        label: String,
        planned: Int,
        taken: Int,
        missed: Int,
        postponed: Int
    ) {
        val rate = if (planned == 0) 0 else (taken * 100.0 / planned).roundToInt()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }

        val labelView = TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
        }
        card.addView(labelView)

        val rateView = TextView(this).apply {
            text = "%$rate"
            textSize = 34f
            setTypeface(Typeface.create("serif", Typeface.BOLD))
            setTextColor(rateColor(rate))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        card.addView(rateView)

        val countView = TextView(this).apply {
            text = "$taken / $planned doz içildi"
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
        }
        card.addView(countView)

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        statsRow.addView(miniStat("İçildi", taken, R.color.accent_blue, 0))
        statsRow.addView(miniStat("İçilmedi", missed, R.color.accent_red, 8))
        statsRow.addView(miniStat("Ertelendi", postponed, R.color.accent_orange, 8))
        card.addView(statsRow)

        llReportContent.addView(card)
    }

    private fun miniStat(label: String, value: Int, colorRes: Int, startMarginDp: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_soft)
            setPadding(dp(6), dp(10), dp(6), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { marginStart = dp(startMarginDp) }

            addView(TextView(context).apply {
                text = value.toString()
                textSize = 18f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, colorRes))
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = label
                textSize = 11f
                setTextColor(ContextCompat.getColor(context, R.color.text_muted))
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            })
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

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = summary.name
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_dark))
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        })
        titleRow.addView(TextView(this).apply {
            text = "%${summary.rate}"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(rateColor(summary.rate))
        })
        card.addView(titleRow)

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            this.progress = summary.rate
            progressTintList = ColorStateList.valueOf(rateColor(summary.rate))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        card.addView(progress)

        val detail = TextView(this).apply {
            text = "İçildi: ${summary.taken}   •   İçilmedi: ${summary.missed}   •   Ertelendi: ${summary.postponed}"
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        card.addView(detail)

        llReportContent.addView(card)
    }

    private fun addWeekRow(
        title: String,
        range: String,
        planned: Int,
        taken: Int,
        missed: Int,
        postponed: Int,
        onClick: () -> Unit
    ) {
        val rate = if (planned == 0) 0 else (taken * 100.0 / planned).roundToInt()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(14), dp(12), dp(10), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        }
        texts.addView(TextView(this).apply {
            text = "$title  •  $range"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_dark))
        })
        texts.addView(TextView(this).apply {
            text = if (planned == 0) {
                "Kayıt yok"
            } else {
                "İçildi: $taken   •   İçilmedi: $missed   •   Ertelendi: $postponed"
            }
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        })
        card.addView(texts)

        card.addView(TextView(this).apply {
            text = if (planned == 0) "—" else "%$rate"
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (planned == 0) Color.parseColor("#A69F92") else rateColor(rate))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
        })

        card.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_chevron_right)
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(2) }
        })

        llReportContent.addView(card)
    }

    private fun addSectionTitle(title: String) {
        val tv = TextView(this).apply {
            text = title
            textSize = 18f
            setTypeface(Typeface.create("serif", Typeface.BOLD))
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_dark))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }
        llReportContent.addView(tv)
    }

    private fun addHint(hint: String) {
        val tv = TextView(this).apply {
            text = hint
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        llReportContent.addView(tv)
    }

    private fun addInfoText(text: String) {
        val tv = TextView(this).apply {
            this.text = text
            textSize = 14f
            gravity = Gravity.START
            setLineSpacing(dp(2).toFloat(), 1f)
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

    private fun addEmptyState(message: String) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(24), dp(28), dp(24), dp(28))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        container.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_pill)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { bottomMargin = dp(12) }
        })
        container.addView(TextView(this).apply {
            text = message
            textSize = 14f
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextColor(ContextCompat.getColor(this@ReportActivity, R.color.text_muted))
        })
        llReportContent.addView(container)
    }

    private fun rateColor(rate: Int): Int = Color.parseColor(
        when {
            rate >= 80 -> "#2F5D9C"
            rate >= 50 -> "#D9822B"
            else -> "#B8453C"
        }
    )

    private fun currentMonday(): LocalDate = LocalDate.now().with(DayOfWeek.MONDAY)

    private fun monthLabel(ym: YearMonth): String {
        val text = ym.atDay(1).format(DateTimeFormatter.ofPattern("MMMM yyyy", trLocale))
        return text.replaceFirstChar { it.titlecase(trLocale) }
    }

    private fun shortRangeLabel(start: LocalDate, end: LocalDate): String {
        val startFmt = start.format(DateTimeFormatter.ofPattern("d MMM", trLocale))
        val endFmt = end.format(DateTimeFormatter.ofPattern("d MMM", trLocale))
        return "$startFmt - $endFmt"
    }

    private fun weekRangeLabel(start: LocalDate, end: LocalDate): String {
        val startMonth = monthLabel(YearMonth.from(start))
        val endMonth = monthLabel(YearMonth.from(end))
        return when {
            start.year == end.year && start.month == end.month ->
                "${start.dayOfMonth} - ${end.dayOfMonth} $endMonth"
            start.year == end.year ->
                "${start.dayOfMonth} ${startMonth.substringBefore(" ")} - ${end.dayOfMonth} $endMonth"
            else ->
                "${start.dayOfMonth} ${startMonth.substringBefore(" ")} - ${end.dayOfMonth} $endMonth"
        }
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
