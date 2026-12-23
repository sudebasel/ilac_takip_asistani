package com.example.ilactakipasistani.model

data class MedicineItem(
    val id: String,
    val name: String,
    val time: String,
    val dose: String,
    val note: String,
    val photoPath: String,
    val colorName: String = "Bilinmiyor",
    val colorHex: String = "#CCCCCC",
    val serverFileName: String = "",
    val lastStatus: String = "Bekliyor",
    val times: List<String> = emptyList()
) {
    /** Gün içindeki tüm hatırlatma saatleri; eski kayıtlarda yalnızca [time] bulunur. */
    val scheduleTimes: List<String>
        get() = times
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .ifEmpty { listOf(time.trim().ifEmpty { "08:00" }) }
}
