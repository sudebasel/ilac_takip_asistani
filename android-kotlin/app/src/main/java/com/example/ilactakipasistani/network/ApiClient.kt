package com.example.ilactakipasistani.network

import com.example.ilactakipasistani.model.MedicineItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class AnalyzeResult(
    val success: Boolean,
    val medicineName: String = "",
    val confidence: Double = 0.0,
    val colorName: String = "Bilinmiyor",
    val colorHex: String = "#CCCCCC",
    val serverFileName: String = "",
    val errorMessage: String = ""
)

data class UsageLog(
    val medicineName: String,
    val date: String,
    val status: String
)

object ApiClient {

    // Uygulama açılınca sırayla denenecek sunucu adresleri
    private val CANDIDATE_URLS = listOf(
        "http://10.0.2.2:5000",    // Android Emülatör -> bilgisayardaki Flask
        "http://127.0.0.1:5000"    // USB telefon + adb reverse tcp:5000 tcp:5000
    )

    fun checkHealth(baseUrl: String, timeoutMs: Int = 4000): Boolean {
        return try {
            val conn = (URL("${baseUrl.trimEnd('/')}/health").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
            }
            val ok = conn.responseCode == 200
            conn.disconnect()
            ok
        } catch (_: Exception) {
            false
        }
    }

    /** Kayıtlı adres ve bilinen adresleri dener; çalışan ilk adresi döndürür. */
    fun discoverBaseUrl(savedUrl: String = ""): String? {
        val candidates = LinkedHashSet<String>()
        val normalizedSaved = savedUrl.trim().trimEnd('/')
        if (normalizedSaved.isNotEmpty()) candidates.add(normalizedSaved)
        candidates.addAll(CANDIDATE_URLS)
        for (url in candidates) {
            if (checkHealth(url, timeoutMs = 1500)) {
                return url
            }
        }
        return null
    }

    fun analyzeBox(baseUrl: String, imageFile: File): AnalyzeResult {
        val boundary = "----IlacTakipBoundary${System.currentTimeMillis()}"
        return try {
            val conn = (URL("$baseUrl/analyze-box").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                doInput = true
                useCaches = false
                connectTimeout = 8000
                readTimeout = 25000
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }

            DataOutputStream(conn.outputStream).use { out ->
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"image\"; filename=\"${imageFile.name}\"\r\n")
                out.writeBytes("Content-Type: image/jpeg\r\n\r\n")
                imageFile.inputStream().use { input -> input.copyTo(out) }
                out.writeBytes("\r\n--$boundary--\r\n")
                out.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseText = BufferedReader(InputStreamReader(stream)).use { it.readText() }
            val json = JSONObject(responseText)

            if (code !in 200..299) {
                return AnalyzeResult(
                    success = false,
                    errorMessage = json.optString("error", "Sunucu hatası ($code)")
                )
            }

            val colorObj = json.optJSONObject("baskin_renk")
            AnalyzeResult(
                success = true,
                medicineName = json.optString("ilac_adi", ""),
                confidence = json.optDouble("guven", 0.0),
                colorName = colorObj?.optString("ad", "Bilinmiyor") ?: "Bilinmiyor",
                colorHex = colorObj?.optString("hex", "#CCCCCC") ?: "#CCCCCC",
                serverFileName = json.optString("dosya_adi", "")
            )
        } catch (e: Exception) {
            AnalyzeResult(success = false, errorMessage = e.localizedMessage ?: "Bağlantı hatası")
        }
    }

    fun registerMedicine(baseUrl: String, item: MedicineItem): Boolean {
        val payload = JSONObject().apply {
            put("ilac_adi", item.name)
            put("saatler", JSONArray().apply { put(item.time) })
            put("doz", item.dose)
            put("not", item.note)
            put("dosya_adi", item.serverFileName)
            put("baskin_renk", JSONObject().apply {
                put("ad", item.colorName)
                put("hex", item.colorHex)
            })
        }
        return postJson("$baseUrl/medicines", payload)
    }

    fun sendLog(baseUrl: String, medicineName: String, plannedTime: String, status: String): Boolean {
        val payload = JSONObject().apply {
            put("ilac_adi", medicineName)
            put("planlanan_saat", plannedTime)
            put("durum", status)
        }
        return postJson("$baseUrl/logs", payload)
    }

    /** Sunucudaki tüm kullanım kayıtlarını getirir. Hata olursa null döner. */
    fun fetchLogs(baseUrl: String): List<UsageLog>? {
        return try {
            val conn = (URL("${baseUrl.trimEnd('/')}/logs").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 4000
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return null
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val arr = JSONObject(text).optJSONArray("logs") ?: JSONArray()
            val logs = mutableListOf<UsageLog>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                logs.add(
                    UsageLog(
                        medicineName = obj.optString("ilac_adi", "").trim().uppercase(),
                        date = obj.optString("tarih", ""),
                        status = obj.optString("durum", "").trim().lowercase()
                    )
                )
            }
            logs
        } catch (_: Exception) {
            null
        }
    }

    private fun postJson(urlStr: String, body: JSONObject): Boolean {
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5000
                readTimeout = 8000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            conn.outputStream.use { os ->
                os.write(body.toString().toByteArray(Charsets.UTF_8))
                os.flush()
            }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        }
    }
}
