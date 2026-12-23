package com.example.ilactakipasistani.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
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
            val legacyTime = obj.optString("time", "08:00")
            val parsedTimes = mutableListOf<String>()
            obj.optJSONArray("times")?.let { timesArr ->
                for (j in 0 until timesArr.length()) {
                    val value = timesArr.optString(j, "").trim()
                    if (value.isNotEmpty()) parsedTimes.add(value)
                }
            }
            val allTimes = if (parsedTimes.isEmpty()) listOf(legacyTime) else parsedTimes
            result.add(
                MedicineItem(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    time = legacyTime,
                    dose = obj.optString("dose", "1 Adet"),
                    note = obj.optString("note", ""),
                    photoPath = obj.optString("photoPath", ""),
                    colorName = obj.optString("colorName", "Bilinmiyor"),
                    colorHex = obj.optString("colorHex", "#CCCCCC"),
                    serverFileName = obj.optString("serverFileName", ""),
                    lastStatus = obj.optString("lastStatus", "Bekliyor"),
                    times = allTimes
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
                    val allTimes = item.scheduleTimes
                    put("id", item.id)
                    put("name", item.name)
                    put("time", allTimes.first())
                    put("times", JSONArray().apply { allTimes.forEach { put(it) } })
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

    fun createUploadImage(context: Context, sourcePath: String): File? {
        if (sourcePath.isBlank()) return null
        val source = File(sourcePath)
        if (!source.exists()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourcePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (bounds.outWidth / (sampleSize * 2) >= 1200 || bounds.outHeight / (sampleSize * 2) >= 1200) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeFile(sourcePath, opts) ?: return null
            var bmp = applyExifRotation(decoded, sourcePath)
            val maxDim = 1000
            val largest = maxOf(bmp.width, bmp.height)
            if (largest > maxDim) {
                val scale = maxDim.toFloat() / largest
                val scaled = Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled != bmp) bmp.recycle()
                bmp = scaled
            }
            val outFile = File(context.cacheDir, "ocr_upload_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { output ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 88, output)
            }
            bmp.recycle()
            outFile
        } catch (_: Exception) {
            null
        }
    }

    private fun applyExifRotation(bitmap: Bitmap, path: String): Bitmap {
        val orientation = try {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
        }
        if (matrix.isIdentity) return bitmap
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated != bitmap) bitmap.recycle()
        return rotated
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
