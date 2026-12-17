# Görsel İlaç Kutusu Tanıma ve Hatırlatma Asistanı

Yaşlı bireyler (babaanne/dede) ve bakıcıları için geliştirilmiş, **Görüntü İşleme (Python + OpenCV + Jupyter Notebook)** ve **Mobil Programlama (Kotlin + Android Studio)** derslerini birleştiren akıllı ilaç takip sistemi.

## Projenin Amacı
1. **Kurulum (Torun / Bakıcı):** İlaç kutusunun fotoğrafını çeker. Python **OpenCV** görüntüyü iyileştirir (gri tonlama, CLAHE kontrast artırma, kenar tespiti) ve **OCR** ile ilacın adını (`ALVERES`, `CİPRALEX` vb.) fotoğraftan otomatik okur.
2. **Kullanım (Babaanne / Yaşlı Birey):** Saati geldiğinde telefonda **ilacın gerçek fotoğrafıyla birlikte bildirim** ve sesli uyarı alır; tek tuşla *"İçtim"* onayını verir.
3. **Raporlama (Torun / Doktor):** Jupyter Notebook üzerinden ilaç kullanım geçmişi ve *"Salı günü Alveres içilmedi"* gibi görsel raporlar incelenir.

## Klasör Yapısı
- `python-goruntu-isleme/` : OpenCV görüntü işleme, OCR ilaç adı tanıma, Flask API ve Jupyter Notebook analiz defterleri
- `android-kotlin/` : Android Studio (Kotlin) mobil uygulaması (kamera, Python OCR API istemcisi, saatli fotoğraflı bildirim ve sesli Babaanne ekranı)

## Geliştirme Takvimi
- **1. Gün (Tamamlandı):** Python OpenCV görüntü işleme boru hattı, OCR ilaç adı çıkarımı, Flask API ve test notebook'u
- **2. Gün (Tamamlandı):** Android Kotlin mobil uygulama (kamera/galeri, `/analyze-box` OCR bağlantısı, `AlarmManager` + `BigPictureStyle` fotoğraflı bildirim, `TextToSpeech` sesli uyarı)
- **3. Gün:** Jupyter Notebook raporlama & grafik paneli, uçtan uca demo ve dokümantasyon

## Çalıştırma (Mobil + Python Bağlantısı)
1. `python-goruntu-isleme/01_goruntu_isleme_test.ipynb` içinde Flask sunucusunu başlatın (`port 5000`).
2. Android Studio ile `android-kotlin/` klasörünü açıp çalıştırın.
   - **Emülatörde:** Sunucu adresi olarak `http://10.0.2.2:5000` kullanın.
   - **USB ile gerçek telefonda:** `adb reverse tcp:5000 tcp:5000` çalıştırıp `http://127.0.0.1:5000` kullanın.
