package com.example.ilactakipasistani.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.ilactakipasistani.model.MedicineItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

object MedicineStorage {
    private const val PREFS_NAME = "ilac_takip_prefs"
    private const val KEY_MEDICINES = "medicines_json"
    private const val KEY_SERVER_URL = "server_url"
    private const val DEFAULT_SERVER_URL = "http://127.0.0.1:5000"

    fun getServerUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_SERVER_URL, DEFAULT_SERVER_URL) ?: DEFAULT_SERVER_URL
    }

    fun setServerUrl(context: Context, url: String) {
        val normalized = url.trim().trimEnd('/')
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SERVER_URL, normalized.ifEmpty { DEFAULT_SERVER_URL })
            .apply()
    }

    fun getMedicines(context: Context): MutableList<MedicineItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_MEDICINES, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val result = mutableListOf<MedicineItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            result.add(
                MedicineItem(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    time = obj.getString("time"),
                    dose = obj.optString("dose", "1 Adet"),
                    note = obj.optString("note", ""),
                    photoPath = obj.optString("photoPath", ""),
                    colorName = obj.optString("colorName", "Bilinmiyor"),
                    colorHex = obj.optString("colorHex", "#CCCCCC"),
                    serverFileName = obj.optString("serverFileName", ""),
                    lastStatus = obj.optString("lastStatus", "Bekliyor")
                )
            )
        }
        return result
    }

    private fun saveAll(context: Context, items: List<MedicineItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("time", item.time)
                    put("dose", item.dose)
                    put("note", item.note)
                    put("photoPath", item.photoPath)
                    put("colorName", item.colorName)
                    put("colorHex", item.colorHex)
                    put("serverFileName", item.serverFileName)
                    put("lastStatus", item.lastStatus)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MEDICINES, arr.toString())
            .apply()
    }

    fun addOrUpdate(context: Context, item: MedicineItem) {
        val list = getMedicines(context)
        val index = list.indexOfFirst { it.id == item.id }
        if (index >= 0) {
            list[index] = item
        } else {
            list.add(0, item)
        }
        saveAll(context, list)
    }

    fun updateStatus(context: Context, id: String, statusLabel: String) {
        val list = getMedicines(context)
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) {
            list[index] = list[index].copy(lastStatus = statusLabel)
            saveAll(context, list)
        }
    }

    fun deleteById(context: Context, id: String) {
        val list = getMedicines(context).filterNot { it.id == id }
        saveAll(context, list)
    }

    fun findById(context: Context, id: String): MedicineItem? {
        return getMedicines(context).firstOrNull { it.id == id }
    }

    fun savePhotoFromUri(context: Context, uri: Uri, fileName: String): File {
        val dir = File(context.filesDir, "photos").apply { mkdirs() }
        val outFile = File(dir, fileName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output)
            }
        }
        return outFile
    }

    fun decodeScaledBitmap(path: String, maxSize: Int = 900): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxSize || bounds.outHeight / sampleSize > maxSize) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeFile(path, opts)
    }
}
