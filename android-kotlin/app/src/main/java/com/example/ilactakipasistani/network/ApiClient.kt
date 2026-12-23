package com.example.ilactakipasistani.network

import com.example.ilactakipasistani.model.MedicineItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Collections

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
    val status: String,
    val plannedTime: String = "",
    val recordedAt: String = ""
)

object ApiClient {

    // Uygulama açılınca sırayla denenecek sunucu adresleri
    private val CANDIDATE_URLS = listOf(
        "http://10.0.2.2:5000",    // Android Emülatör -> bilgisayardaki Flask
        "http://127.0.0.1:5000"    // USB telefon + adb reverse tcp:5000 tcp:5000
    )

    // Render üzerinde çalışan genel (internet) sunucu.
    // Telefon aynı Wi-Fi'de olmasa bile bu adres üzerinden bağlanabilir.
    private const val CLOUD_BASE_URL = "https://ilac-takip-api-sude.onrender.com"

    private const val DISCOVERY_PORT = 5001
    private const val DISCOVERY_MESSAGE = "ILAC_TAKIP_DISCOVER"
    private const val DISCOVERY_TIMEOUT_MS = 2000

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

    /**
     * Aynı Wi-Fi ağında UDP broadcast ile Flask sunucusunu arar.
     * Sunucu 5001 portundan kendi adresini bildirir; böylece telefon ve bilgisayar
     * aynı ağdaysa LAN IP adresini elle yazmak gerekmez.
     */
    private fun discoverViaUdp(): String? {
        return try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 300
                val message = DISCOVERY_MESSAGE.toByteArray(Charsets.UTF_8)

                val targets = LinkedHashSet<InetAddress>()
                targets.add(InetAddress.getByName("255.255.255.255"))
                Collections.list(NetworkInterface.getNetworkInterfaces()).forEach { nif ->
                    if (nif.isUp && !nif.isLoopback) {
                        nif.interfaceAddresses.forEach { address ->
                            address.broadcast?.let { targets.add(it) }
                        }
                    }
                }
                targets.forEach { target ->
                    try {
                        socket.send(DatagramPacket(message, message.size, target, DISCOVERY_PORT))
                    } catch (_: Exception) {
                        // Bazı arayüzlerde broadcast kapalı olabilir; diğerlerini dene.
                    }
                }

                val deadline = System.currentTimeMillis() + DISCOVERY_TIMEOUT_MS
                val buffer = ByteArray(512)
                while (System.currentTimeMillis() < deadline) {
                    val response = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(response)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val text = String(response.data, 0, response.length, Charsets.UTF_8)
                    val json = try {
                        JSONObject(text)
                    } catch (_: Exception) {
                        continue
                    }
                    if (json.optString("service") != "ilac-goruntu-isleme-api") continue
                    val host = response.address?.hostAddress ?: continue
                    val port = json.optInt("port", 5000)
                    return "http://$host:$port"
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Kayıtlı adres, UDP keşfi ve bilinen adresleri dener; çalışan ilk adresi döndürür. */
    fun discoverBaseUrl(savedUrl: String = ""): String? {
        val candidates = LinkedHashSet<String>()
        val normalizedSaved = savedUrl.trim().trimEnd('/')
        if (normalizedSaved.isNotEmpty()) candidates.add(normalizedSaved)
        discoverViaUdp()?.let { candidates.add(it) }
        candidates.addAll(CANDIDATE_URLS)
        if (CLOUD_BASE_URL.isNotBlank()) candidates.add(CLOUD_BASE_URL)
        for (url in candidates) {
            val timeout = if (url.startsWith("https://")) 15000 else 1500
            if (checkHealth(url, timeoutMs = timeout)) {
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
                connectTimeout = 10000
                readTimeout = 120000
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
            put("saatler", JSONArray().apply { item.scheduleTimes.forEach { put(it) } })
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

    fun sendLog(
        baseUrl: String,
        medicineName: String,
        plannedTime: String,
        status: String,
        date: String = ""
    ): Boolean {
        val payload = JSONObject().apply {
            put("ilac_adi", medicineName)
            put("planlanan_saat", plannedTime)
            put("durum", status)
            if (date.isNotBlank()) put("tarih", date)
        }
        return postJson("$baseUrl/logs", payload)
    }

    /** Sunucudaki tüm kullanım kayıtlarını getirir. Hata olursa null döner. */
    fun fetchLogs(baseUrl: String): List<UsageLog>? {
        return try {
            val conn = (URL("${baseUrl.trimEnd('/')}/logs").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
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
                        date = obj.optString("tarih", "").trim(),
                        status = obj.optString("durum", "").trim().lowercase(),
                        plannedTime = obj.optString("planlanan_saat", "").trim(),
                        recordedAt = obj.optString("kayit_zamani", "").trim()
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
