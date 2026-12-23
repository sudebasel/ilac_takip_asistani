package com.example.ilactakipasistani.data

import android.content.Context
import com.example.ilactakipasistani.network.ApiClient
import com.example.ilactakipasistani.network.UsageLog
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cihazda tutulan kullanım kayıtları.
 *
 * Sunucuya (Render ücretsiz katmanı, internet kesintisi vb.) ulaşılamasa bile
 * "İçtim / 15 Dk Ertele / İçmedim" seçimleri burada saklanır; raporlar cihazdaki
 * kayıtlarla sunucudaki kayıtları birleştirerek gösterilir. Bağlantı kurulunca
 * yüklenmemiş kayıtlar sunucuya otomatik gönderilir.
 */
data class LocalLogEntry(
    val medicineName: String,
    val date: String,
    val plannedTime: String,
    val status: String,
    val recordedAtMs: Long,
    val recordedAt: String,
    val uploaded: Boolean,
    val doseKey: String
)

object LocalLogStore {
    private const val PREFS_NAME = "ilac_takip_prefs"
    private const val KEY_LOCAL_LOGS = "local_logs_json"
    private const val MAX_STORED_LOGS = 2000

    private val trLocale = Locale.forLanguageTag("tr-TR")

    private fun todayIso(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())

    private fun nowIso(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).format(Date())

    private fun doseKey(name: String, date: String, time: String): String =
        "${name.trim().uppercase(trLocale)}|${date.trim()}|${time.trim()}"

    /**
     * Kullanım durumunu cihaza kaydeder. Aynı ilaç + gün + planlanan saat için
     * daha önce kayıt varsa (ör. ertelendi → içildi) son kayıt geçerli olur.
     */
    @Synchronized
    fun addLog(
        context: Context,
        medicineName: String,
        plannedTime: String,
        status: String,
        date: String = todayIso()
    ): LocalLogEntry {
        val cleanName = medicineName.trim().uppercase(trLocale)
        val cleanTime = plannedTime.trim()
        val cleanStatus = status.trim().lowercase(Locale.ROOT)
        val cleanDate = date.trim().ifEmpty { todayIso() }
        val key = doseKey(cleanName, cleanDate, cleanTime)
        val entry = LocalLogEntry(
            medicineName = cleanName,
            date = cleanDate,
            plannedTime = cleanTime,
            status = cleanStatus,
            recordedAtMs = System.currentTimeMillis(),
            recordedAt = nowIso(),
            uploaded = false,
            doseKey = key
        )
        val current = readEntries(context).filterNot { it.doseKey == key } + entry
        saveEntries(context, trimToLimit(current))
        return entry
    }

    @Synchronized
    fun getLogs(context: Context): List<LocalLogEntry> = readEntries(context)

    @Synchronized
    fun toUsageLogs(context: Context): List<UsageLog> =
        readEntries(context).map { entry ->
            UsageLog(
                medicineName = entry.medicineName,
                date = entry.date,
                status = entry.status,
                plannedTime = entry.plannedTime,
                recordedAt = entry.recordedAt
            )
        }

    @Synchronized
    fun pendingLogs(context: Context): List<LocalLogEntry> =
        readEntries(context).filter { !it.uploaded }

    @Synchronized
    fun markUploaded(context: Context, uploadedEntries: List<LocalLogEntry>) {
        if (uploadedEntries.isEmpty()) return
        val uploadedIds = uploadedEntries.map { it.doseKey to it.recordedAtMs }.toSet()
        val updated = readEntries(context).map { entry ->
            if (!entry.uploaded && (entry.doseKey to entry.recordedAtMs) in uploadedIds) {
                entry.copy(uploaded = true)
            } else {
                entry
            }
        }
        saveEntries(context, updated)
    }

    /**
     * Sunucuya henüz gönderilememiş cihaz kayıtlarını yükler.
     * Dönüş değeri başarıyla yüklenen kayıt sayısıdır.
     */
    fun syncPendingLogs(context: Context, baseUrl: String): Int {
        if (baseUrl.isBlank()) return 0
        val pending = pendingLogs(context).take(100)
        if (pending.isEmpty()) return 0
        val sent = mutableListOf<LocalLogEntry>()
        for (entry in pending) {
            val ok = ApiClient.sendLog(
                baseUrl = baseUrl,
                medicineName = entry.medicineName,
                plannedTime = entry.plannedTime,
                status = entry.status,
                date = entry.date
            )
            if (ok) {
                sent.add(entry)
            } else {
                break
            }
        }
        markUploaded(context, sent)
        return sent.size
    }

    private fun readEntries(context: Context): List<LocalLogEntry> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_LOCAL_LOGS, "[]") ?: "[]"
        val result = mutableListOf<LocalLogEntry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("ilac_adi", "").trim()
                val date = obj.optString("tarih", "").trim()
                val time = obj.optString("planlanan_saat", "").trim()
                val status = obj.optString("durum", "").trim().lowercase(Locale.ROOT)
                if (name.isEmpty() || date.isEmpty() || status.isEmpty()) continue
                result.add(
                    LocalLogEntry(
                        medicineName = name,
                        date = date,
                        plannedTime = time,
                        status = status,
                        recordedAtMs = obj.optLong("kayit_zamani_ms", 0L),
                        recordedAt = obj.optString("kayit_zamani", ""),
                        uploaded = obj.optBoolean("yuklendi", false),
                        doseKey = doseKey(name, date, time)
                    )
                )
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return result
    }

    private fun saveEntries(context: Context, entries: List<LocalLogEntry>) {
        val arr = JSONArray()
        entries.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("ilac_adi", entry.medicineName)
                    put("tarih", entry.date)
                    put("planlanan_saat", entry.plannedTime)
                    put("durum", entry.status)
                    put("kayit_zamani_ms", entry.recordedAtMs)
                    put("kayit_zamani", entry.recordedAt)
                    put("yuklendi", entry.uploaded)
                }
            )
        }
        // commit: "İçtim" sonrası ekran kapansa bile kayıt kaybolmasın.
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LOCAL_LOGS, arr.toString())
            .commit()
    }

    private fun trimToLimit(entries: List<LocalLogEntry>): List<LocalLogEntry> {
        if (entries.size <= MAX_STORED_LOGS) return entries
        val overflow = entries.size - MAX_STORED_LOGS
        val mutable = entries.toMutableList()
        var removed = 0
        // Önce yüklenmiş eski kayıtları, yetmezse en eskileri sil.
        val iterator = mutable.listIterator()
        while (iterator.hasNext() && removed < overflow) {
            val entry = iterator.next()
            if (entry.uploaded) {
                iterator.remove()
                removed++
            }
        }
        while (mutable.size > MAX_STORED_LOGS) {
            mutable.removeAt(0)
        }
        return mutable
    }
}
