# Görsel İlaç Kutusu Tanıma ve Hatırlatma Asistanı

Yaşlı bireyler (babaanne/dede) ve bakıcıları için geliştirilmiş, **Görüntü İşleme (Python + OpenCV + Jupyter Notebook)** ve **Mobil Programlama (Kotlin + Android Studio)** derslerini birleştiren akıllı ilaç takip sistemi.

## Projenin Amacı
1. **Kurulum (Torun / Bakıcı):** İlaç kutusunun fotoğrafını çeker. Python **OpenCV** görüntüyü iyileştirir (gri tonlama, CLAHE kontrast artırma, kenar tespiti) ve **OCR** ile ilacın adını (`ALVERES`, `CİPRALEX` vb.) fotoğraftan otomatik okur.
2. **Kullanım (Babaanne / Yaşlı Birey):** Saati geldiğinde telefonda **ilacın gerçek fotoğrafıyla birlikte bildirim** ve sesli uyarı alır; tek tuşla *"İçtim"* onayını verir.
3. **Raporlama (Torun / Doktor):** Jupyter Notebook üzerinden ilaç kullanım geçmişi ve *"Salı günü Alveres içilmedi"* gibi görsel raporlar incelenir.

## Klasör Yapısı
- `python-goruntu-isleme/` : OpenCV görüntü işleme, OCR ilaç adı tanıma, Flask API ve Jupyter Notebook analiz defterleri
- `android-kotlin/` : Android Studio (Kotlin) mobil uygulaması *(2. Gün eklenecek)*

## Geliştirme Takvimi
- **1. Gün:** Python OpenCV görüntü işleme boru hattı, OCR ilaç adı çıkarımı, Flask API ve test notebook'u
- **2. Gün:** Android Kotlin mobil uygulama (kamera, API bağlantısı, saatli fotoğraflı bildirim)
- **3. Gün:** Jupyter Notebook raporlama & grafik paneli, uçtan uca demo ve dokümantasyon
