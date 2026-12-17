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

object ApiClient {

    fun checkHealth(baseUrl: String): Boolean {
        return try {
            val conn = (URL("$baseUrl/health").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 4000
            }
            conn.responseCode == 200
        } catch (_: Exception) {
            false
        }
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
