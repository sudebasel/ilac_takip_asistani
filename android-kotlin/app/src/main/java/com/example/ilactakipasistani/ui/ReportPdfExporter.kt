package com.example.ilactakipasistani.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

data class ReportDose(
    val date: LocalDate,
    val plannedTime: String,
    val medicineName: String,
    val status: String
)

data class ReportPdfInput(
    val title: String,
    val periodLabel: String,
    val doses: List<ReportDose>,
    val calendarMonth: YearMonth? = null
)

/** Seçili haftalık/aylık raporu Android'in yerleşik PdfDocument altyapısıyla paylaşılabilir PDF'e dönüştürür. */
object ReportPdfExporter {

    fun export(context: Context, input: ReportPdfInput): File? {
        return try {
            val dir = File(context.cacheDir, "reports").apply { mkdirs() }
            // Önceki geçici raporları temizle; yalnızca en güncel PDF kalsın.
            dir.listFiles()?.forEach { it.delete() }

            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
            val prefix = if (input.calendarMonth != null) "Aylik" else "Haftalik"
            val outFile = File(dir, "IlacRaporu_${prefix}_$stamp.pdf")
            PdfReportBuilder(input).build(outFile)
            outFile
        } catch (_: Exception) {
            null
        }
    }

    fun createShareIntent(context: Context, file: File, periodLabel: String): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "İlaç Kullanım Raporu - $periodLabel")
            putExtra(Intent.EXTRA_TEXT, "İlaç kullanım raporu ($periodLabel) ektedir.")
            clipData = ClipData.newRawUri("İlaç Raporu", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

private class PdfReportBuilder(private val input: ReportPdfInput) {

    private val doc = PdfDocument()
    private lateinit var page: PdfDocument.Page
    private lateinit var canvas: Canvas
    private var pageNumber = 0
    private var y = 0f

    private val trLocale = Locale.forLanguageTag("tr-TR")
    private val dateFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy", trLocale)
    private val shortDateFmt = DateTimeFormatter.ofPattern("d MMMM yyyy", trLocale)

    private val ink = Color.rgb(28, 37, 52)
    private val muted = Color.rgb(104, 113, 126)
    private val navy = Color.rgb(27, 47, 85)
    private val blue = Color.rgb(47, 93, 156)
    private val amber = Color.rgb(217, 130, 43)
    private val red = Color.rgb(184, 69, 60)
    private val bg = Color.rgb(247, 244, 238)
    private val card = Color.WHITE
    private val border = Color.rgb(227, 219, 206)
    private val surfaceSoft = Color.rgb(242, 237, 228)

    private val sans = Typeface.create("sans-serif", Typeface.NORMAL)
    private val sansBold = Typeface.create("sans-serif", Typeface.BOLD)
    private val serifBold = Typeface.create("serif", Typeface.BOLD)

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

    fun build(outFile: File) {
        startPage(continuation = false)

        val taken = input.doses.count { it.status == "icildi" }
        val missed = input.doses.count { it.status == "icilmedi" }
        val postponed = input.doses.count { it.status == "ertelendi" }
        drawSummaryCard(input.doses.size, taken, missed, postponed)

        val summaries = summarize(input.doses)
        input.calendarMonth?.let { drawCalendar(it) }

        drawSectionTitle("İlaç Bazında Kullanım")
        summaries.forEach { drawMedicineSummary(it) }

        drawProblems()

        drawSectionTitle("Dönem Özeti")
        val periodWord = if (input.calendarMonth != null) "ay" else "hafta"
        if (summaries.isEmpty()) {
            drawWrapped(
                "Bu dönem için ilaç kullanım kaydı bulunmuyor.",
                MARGIN, CONTENT_WIDTH, bodyPaint(10.5f, ink), 16f
            )
            y += 6f
        } else {
            summaries.forEach { summary ->
                var sentence = "${summary.name} ilacı bu $periodWord ${summary.planned} dozdan " +
                    "${summary.taken} tanesinde içildi (doz uyumu %${summary.rate})."
                if (summary.missed > 0) sentence += " ${summary.missed} doz içilmedi."
                if (summary.postponed > 0) sentence += " ${summary.postponed} doz ertelendi."
                drawWrapped("•  $sentence", MARGIN, CONTENT_WIDTH, bodyPaint(10.5f, ink), 16f)
                y += 3f
            }
        }

        finishPage()
        FileOutputStream(outFile).use { output -> doc.writeTo(output) }
        doc.close()
    }

    // ---------------------------------------------------------------------
    // Sayfa yönetimi
    // ---------------------------------------------------------------------

    private fun startPage(continuation: Boolean) {
        pageNumber += 1
        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
        page = doc.startPage(pageInfo)
        canvas = page.canvas
        canvas.drawColor(bg)

        if (!continuation) {
            // Başlık bandı
            canvas.drawRect(0f, 0f, PAGE_WIDTH_F, 122f, fillPaint(navy))
            drawTextTop(input.title, MARGIN, 30f, textPaint(21f, Color.WHITE, serifBold))
            drawTextTop(
                "İlaç Takip Asistanı  •  Kişisel ilaç kullanım raporu",
                MARGIN, 64f, textPaint(9.5f, Color.rgb(213, 222, 237), sans)
            )
            drawTextTop(input.periodLabel, MARGIN, 84f, textPaint(14f, Color.WHITE, sansBold))
            val created = "Oluşturma: " + LocalDateTime.now().format(
                DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", trLocale)
            )
            val createdPaint = textPaint(9f, Color.rgb(213, 222, 237), sans)
            drawTextRight(created, PAGE_WIDTH_F - MARGIN, 89f, createdPaint)
            y = 144f
        } else {
            drawTextTop("${input.title} (devam)", MARGIN, 34f, textPaint(9.5f, muted, sansBold))
            canvas.drawLine(MARGIN, 50f, PAGE_WIDTH_F - MARGIN, 50f, strokePaint(border, 1f))
            y = 64f
        }
    }

    private fun ensureSpace(height: Float) {
        if (y + height > CONTENT_BOTTOM) {
            finishPage()
            startPage(continuation = true)
        }
    }

    private fun finishPage() {
        val footerY = PAGE_HEIGHT - 26f
        canvas.drawLine(MARGIN, footerY - 14f, PAGE_WIDTH_F - MARGIN, footerY - 14f, strokePaint(border, 1f))
        drawTextTop(
            "İlaç Takip Asistanı  •  Otomatik oluşturulan kullanım raporu",
            MARGIN, footerY - 8f, textPaint(8.5f, muted, sans)
        )
        drawTextRight("Sayfa $pageNumber", PAGE_WIDTH_F - MARGIN, footerY - 8f, textPaint(8.5f, muted, sans))
        doc.finishPage(page)
    }

    // ---------------------------------------------------------------------
    // Bölümler
    // ---------------------------------------------------------------------

    private fun drawSummaryCard(planned: Int, taken: Int, missed: Int, postponed: Int) {
        val rate = if (planned == 0) 0 else (taken * 100.0 / planned).roundToInt()
        ensureSpace(124f)
        val top = y
        val bottom = top + 112f
        val rect = RectF(MARGIN, top, PAGE_WIDTH_F - MARGIN, bottom)
        canvas.drawRoundRect(rect, 14f, 14f, fillPaint(card))
        canvas.drawRoundRect(rect, 14f, 14f, strokePaint(border, 1f))

        drawTextTop("%$rate", MARGIN + 18f, top + 16f, textPaint(38f, rateColor(rate), serifBold))
        drawTextTop("Doz Uyumu", MARGIN + 20f, top + 66f, textPaint(9.5f, muted, sansBold))
        drawTextTop("$taken / $planned doz içildi", MARGIN + 20f, top + 82f, textPaint(9.5f, ink, sans))

        val boxX = MARGIN + 184f
        val boxTop = top + 24f
        val boxH = 64f
        val gap = 6f
        val boxW = ((PAGE_WIDTH_F - MARGIN - 14f) - boxX - gap * 2) / 3f
        val stats = listOf(
            Triple("İçildi", taken, blue),
            Triple("İçilmedi", missed, red),
            Triple("Ertelendi", postponed, amber)
        )
        stats.forEachIndexed { index, (label, value, color) ->
            val left = boxX + index * (boxW + gap)
            val r = RectF(left, boxTop, left + boxW, boxTop + boxH)
            canvas.drawRoundRect(r, 10f, 10f, fillPaint(tintBg(color)))
            drawTextCenter(value.toString(), left + boxW / 2f, boxTop + 11f, textPaint(18f, color, sansBold))
            drawTextCenter(label, left + boxW / 2f, boxTop + 39f, textPaint(8.5f, muted, sans))
        }
        y = bottom + 8f
    }

    private fun drawSectionTitle(title: String) {
        ensureSpace(38f)
        y += 8f
        drawTextTop(title, MARGIN, y, textPaint(14.5f, ink, serifBold))
        y += 23f
        canvas.drawRect(MARGIN, y, MARGIN + 28f, y + 2.5f, fillPaint(navy))
        y += 10f
    }

    private fun drawCalendar(month: YearMonth) {
        val firstDay = month.atDay(1)
        val lastDay = month.atEndOfMonth()
        val firstMonday = firstDay.with(DayOfWeek.MONDAY)
        val lastSunday = lastDay.with(DayOfWeek.SUNDAY)
        val weeks = ((ChronoUnit.DAYS.between(firstMonday, lastSunday) + 1) / 7).toInt()

        drawSectionTitle("Ayın Takvimi")
        drawLegend()

        val weekdayLabels = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
        val gap = 4f
        val cellW = (CONTENT_WIDTH - gap * 6) / 7f
        val cellH = 28f
        val headerH = 18f
        val gridHeight = headerH + weeks * (cellH + gap)
        ensureSpace(gridHeight + 14f)

        val gridTop = y
        weekdayLabels.forEachIndexed { index, label ->
            drawTextCenter(label, MARGIN + index * (cellW + gap) + cellW / 2f, gridTop, textPaint(8.5f, muted, sansBold))
        }

        val dosesByDate = input.doses.groupBy { it.date }
        var cellTop = gridTop + headerH
        for (week in 0 until weeks) {
            val weekStart = firstMonday.plusWeeks(week.toLong())
            for (dayIndex in 0 until 7) {
                val date = weekStart.plusDays(dayIndex.toLong())
                val left = MARGIN + dayIndex * (cellW + gap)
                val r = RectF(left, cellTop, left + cellW, cellTop + cellH)
                val inMonth = YearMonth.from(date) == month
                val state = if (inMonth) dayState(dosesByDate[date].orEmpty()) else "none"
                val fill = when {
                    !inMonth -> Color.rgb(244, 240, 233)
                    state == "taken" -> blue
                    state == "postponed" -> amber
                    state == "missed" -> red
                    else -> Color.rgb(242, 238, 230)
                }
                canvas.drawRoundRect(r, 6f, 6f, fillPaint(fill))
                val textColor = when {
                    !inMonth -> Color.rgb(190, 183, 172)
                    state == "taken" || state == "postponed" || state == "missed" -> Color.WHITE
                    else -> muted
                }
                val paint = textPaint(
                    if (state == "taken" || state == "postponed" || state == "missed") 10f else 9.5f,
                    textColor,
                    if (state == "taken" || state == "postponed" || state == "missed") sansBold else sans
                )
                drawTextCenter(date.dayOfMonth.toString(), left + cellW / 2f, cellTop + 7f, paint)
            }
            cellTop += cellH + gap
        }
        y = gridTop + gridHeight + 8f
    }

    private fun drawLegend() {
        val items = listOf(
            Triple("İçildi", blue, 0),
            Triple("Ertelendi", amber, 1),
            Triple("İçilmedi", red, 2),
            Triple("Kayıt yok", Color.rgb(242, 238, 230), 3)
        )
        var x = MARGIN
        val top = y
        items.forEach { (label, color, _) ->
            val dot = RectF(x, top + 2f, x + 9f, top + 11f)
            canvas.drawRoundRect(dot, 2.5f, 2.5f, fillPaint(color))
            val paint = textPaint(8.5f, muted, sans)
            drawTextTop(label, x + 13f, top, paint)
            x += 13f + paint.measureText(label) + 16f
        }
        y = top + 20f
    }

    private fun drawMedicineSummary(summary: MedicineSummary) {
        val cardHeight = 56f
        ensureSpace(cardHeight + 10f)
        val top = y
        val rect = RectF(MARGIN, top, PAGE_WIDTH_F - MARGIN, top + cardHeight)
        canvas.drawRoundRect(rect, 10f, 10f, fillPaint(card))
        canvas.drawRoundRect(rect, 10f, 10f, strokePaint(border, 1f))

        val rate = summary.rate
        val ratePaint = textPaint(11.5f, rateColor(rate), sansBold)
        drawTextRight("%$rate", PAGE_WIDTH_F - MARGIN - 12f, top + 10f, ratePaint)
        drawTextTop(summary.name, MARGIN + 12f, top + 10f, textPaint(11.5f, ink, sansBold))

        // İnce ilerleme çubuğu
        val barLeft = MARGIN + 12f
        val barRight = PAGE_WIDTH_F - MARGIN - 12f
        val barTop = top + 30f
        val barH = 5.5f
        canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barTop + barH), 2.5f, 2.5f, fillPaint(Color.rgb(238, 233, 224)))
        val fillWidth = (barRight - barLeft) * (rate.coerceIn(0, 100) / 100f)
        if (fillWidth > 0f) {
            canvas.drawRoundRect(
                RectF(barLeft, barTop, barLeft + fillWidth, barTop + barH),
                2.5f, 2.5f, fillPaint(rateColor(rate))
            )
        }

        drawTextTop(
            "İçildi: ${summary.taken}   •   İçilmedi: ${summary.missed}   •   Ertelendi: ${summary.postponed}",
            MARGIN + 12f, top + 40f, textPaint(9f, muted, sans)
        )
        y = top + cardHeight + 8f
    }

    private fun drawProblems() {
        drawSectionTitle("Dikkat Gerektiren Durumlar")
        val problems = input.doses
            .filter { it.status == "icilmedi" || it.status == "ertelendi" }
            .sortedWith(compareBy({ it.date }, { it.plannedTime }, { it.medicineName }))

        if (problems.isEmpty()) {
            val paint = textPaint(10.5f, blue, sansBold)
            drawWrapped("Bu dönemde tüm dozlar zamanında içildi.", MARGIN, CONTENT_WIDTH, paint, 16f)
            y += 6f
            return
        }

        val paint = bodyPaint(10.5f, ink)
        problems.take(30).forEach { dose ->
            val timePart = if (dose.plannedTime.isNotBlank()) " ${dose.plannedTime}" else ""
            val statusText = if (dose.status == "icilmedi") "içilmedi" else "ertelendi"
            val line = "•  ${dose.date.format(dateFmt)}$timePart  —  ${dose.medicineName} dozu $statusText."
            drawWrapped(line, MARGIN, CONTENT_WIDTH, paint, 16f)
            y += 3f
        }
        if (problems.size > 30) {
            drawWrapped(
                "•  +${problems.size - 30} kayıt daha (ayrıntı için uygulamadaki rapora bakın).",
                MARGIN, CONTENT_WIDTH, textPaint(9.5f, muted, sans), 15f
            )
            y += 4f
        }
    }

    // ---------------------------------------------------------------------
    // Çizim yardımcıları
    // ---------------------------------------------------------------------

    private fun drawWrapped(
        text: String,
        x: Float,
        maxWidth: Float,
        paint: Paint,
        lineHeight: Float,
        bulletIndent: Float = 0f
    ) {
        val lines = wrapLines(text, maxWidth, paint)
        lines.forEach { line ->
            ensureSpace(lineHeight)
            drawTextTop(line, x + bulletIndent, y, paint)
            y += lineHeight
        }
    }

    private fun wrapLines(text: String, maxWidth: Float, paint: Paint): List<String> {
        val result = mutableListOf<String>()
        for (paragraph in text.split("\n")) {
            if (paragraph.isBlank()) {
                result.add("")
                continue
            }
            var current = ""
            for (word in paragraph.trim().split(Regex("\\s+"))) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (current.isEmpty() || paint.measureText(candidate) <= maxWidth) {
                    current = candidate
                } else {
                    result.add(current)
                    current = word
                }
            }
            if (current.isNotEmpty()) result.add(current)
        }
        return result.ifEmpty { listOf("") }
    }

    private fun drawTextTop(text: String, x: Float, top: Float, paint: Paint) {
        val baseline = top - paint.fontMetrics.ascent
        canvas.drawText(text, x, baseline, paint)
    }

    private fun drawTextRight(text: String, rightX: Float, top: Float, paint: Paint) {
        val baseline = top - paint.fontMetrics.ascent
        canvas.drawText(text, rightX - paint.measureText(text), baseline, paint)
    }

    private fun drawTextCenter(text: String, centerX: Float, top: Float, paint: Paint) {
        val baseline = top - paint.fontMetrics.ascent
        canvas.drawText(text, centerX - paint.measureText(text) / 2f, baseline, paint)
    }

    private fun textPaint(size: Float, color: Int, typeface: Typeface): Paint {
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            this.typeface = typeface
        }
    }

    private fun bodyPaint(size: Float, color: Int): Paint = textPaint(size, color, sans)

    private fun fillPaint(color: Int): Paint {
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
    }

    private fun strokePaint(color: Int, width: Float): Paint {
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = width
        }
    }

    private fun rateColor(rate: Int): Int = when {
        rate >= 80 -> blue
        rate >= 50 -> amber
        else -> red
    }

    private fun tintBg(color: Int): Int = when (color) {
        blue -> Color.rgb(230, 237, 248)
        red -> Color.rgb(248, 231, 229)
        else -> Color.rgb(251, 239, 227)
    }

    private fun summarize(doses: List<ReportDose>): List<MedicineSummary> {
        val map = sortedMapOf<String, MedicineSummary>()
        for (dose in doses) {
            val summary = map.getOrPut(dose.medicineName) { MedicineSummary(dose.medicineName) }
            summary.planned += 1
            when (dose.status) {
                "icildi" -> summary.taken += 1
                "icilmedi" -> summary.missed += 1
                "ertelendi" -> summary.postponed += 1
            }
        }
        return map.values.toList()
    }

    private fun dayState(doses: List<ReportDose>): String {
        if (doses.isEmpty()) return "none"
        return when {
            doses.any { it.status == "icilmedi" } -> "missed"
            doses.any { it.status == "ertelendi" } -> "postponed"
            doses.all { it.status == "icildi" } -> "taken"
            else -> "none"
        }
    }

    companion object {
        private const val PAGE_WIDTH = 595
        private const val PAGE_HEIGHT = 842
        private const val MARGIN = 40f
        private const val PAGE_WIDTH_F = 595f
        private const val CONTENT_WIDTH = 515f
        private const val CONTENT_BOTTOM = 790f
    }
}
