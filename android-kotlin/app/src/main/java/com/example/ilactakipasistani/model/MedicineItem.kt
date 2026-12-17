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
    val lastStatus: String = "Bekliyor"
)
