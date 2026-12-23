# Görsel İlaç Kutusu Tanıma ve Hatırlatma Asistanı

Yaşlı bireyler ve bakıcıları için geliştirilmiş, **Görüntü İşleme (Python + OpenCV + OCR + Jupyter Notebook)** ve **Mobil Programlama (Kotlin + Android Studio)** derslerini birleştiren akıllı ilaç takip sistemi.

## Projenin Amacı

1. **Kurulum (Torun / Bakıcı):** İlaç kutusunun fotoğrafını çeker. Python tarafında **OpenCV** görüntüyü iyileştirir (gri tonlama, CLAHE kontrast artırma, Canny kenar tespiti, keskinleştirme) ve **OCR** ile ilacın adını (`ALVERES`, `CIPRALEX` vb.) fotoğraftan otomatik okur.
2. **Kullanım (Babaanne / Yaşlı Birey):** Saati geldiğinde telefonda **ilacın fotoğrafıyla birlikte bildirim** ve Türkçe **sesli uyarı** alır; tek tuşla *"İçtim"*, *"15 Dk Ertele"* veya *"İçilmedi"* seçeneğini işaretler.
3. **Raporlama (Torun / Doktor):** Uygulama içinde haftalık/aylık kullanım raporları, renkli aylık takvim ve güne dokununca doz detayı görüntülenir; rapor **PDF olarak paylaşılabilir**. Ayrıca Jupyter Notebook üzerinden ilaç kullanım geçmişi analiz edilir; günlük/haftalık özetler, *"Salı günü ALVERES ilacı kullanılmadı"* gibi anlaşılır Türkçe rapor cümleleri ve grafikler üretilir.

## Kullanılan Teknolojiler

| Katman | Teknoloji |
|---|---|
| Görüntü işleme | Python 3.12, OpenCV (`opencv-python`), NumPy |
| OCR | RapidOCR (`rapidocr-onnxruntime`) |
| API | Flask |
| Analiz / Raporlama | Jupyter Notebook, pandas, matplotlib, Pillow |
| Mobil | Kotlin, Android Studio, RecyclerView, AlarmManager, NotificationManager, TextToSpeech, PdfDocument, FileProvider |
| Ağ | Android `HttpURLConnection` ↔ Flask REST API (JSON / multipart) |

## Klasör Yapısı

```
ilac_takip_asistani/
├── README.md
├── python-goruntu-isleme/
│   ├── image_processor.py          # OpenCV ön işleme, OCR, baskın renk çıkarma
│   ├── server.py                   # Flask API (ilaç, log, analiz uç noktaları)
│   ├── usage_analyzer.py           # 3. gün: kullanım analizi, rapor cümleleri, grafikler
│   ├── test_day1.py                # 1. gün doğrulama betiği
│   ├── demo_uctan_uca.py           # 3. gün uçtan uca demo betiği
│   ├── requirements.txt
│   ├── 01_goruntu_isleme_test.ipynb
│   ├── 02_kullanim_analizi.ipynb
│   └── data/
│       ├── samples/                # Örnek ilaç kutusu görselleri
│       ├── uploads/                # API'ye yüklenen fotoğraflar
│       ├── previews/               # OpenCV + OCR önizleme görselleri
│       ├── demo_medicines.json     # Demo ilaç listesi (gerçek kayıt yoksa)
│       └── demo_logs.json          # Demo kullanım kayıtları (gerçek kayıt yoksa)
└── android-kotlin/
    └── app/src/main/
        ├── AndroidManifest.xml
        ├── java/com/example/ilactakipasistani/
        │   ├── model/MedicineItem.kt
        │   ├── data/MedicineStorage.kt
        │   ├── data/LocalLogStore.kt
        │   ├── network/ApiClient.kt
        │   ├── alarm/AlarmHelper.kt
        │   ├── alarm/AlarmReceiver.kt
        │   ├── alarm/AlarmSoundService.kt
        │   ├── ui/MainActivity.kt
        │   ├── ui/AddMedicineActivity.kt
        │   ├── ui/GrandmaAlertActivity.kt
        │   ├── ui/MedicineAdapter.kt
        │   ├── ui/ReportActivity.kt
        │   └── ui/ReportPdfExporter.kt
        └── res/
            ├── layout/...
            ├── drawable/...
            ├── values/...
            └── xml/file_paths.xml
```

## Kurulum (Windows)

### Python Tarafı

```powershell
cd C:\Users\<kullanici>\Desktop\ilac_takip_asistani\python-goruntu-isleme
pip install -r requirements.txt
```

Kurulumdan sonra 1. gün doğrulama testi:

```powershell
python test_day1.py
```

Jupyter Notebook'u başlatmak için:

```powershell
cd C:\Users\<kullanici>\Desktop\ilac_takip_asistani\python-goruntu-isleme
jupyter notebook
```

> **Not:** Jupyter'de notebook açıldığında kernel olarak paketlerin kurulu olduğu Python ortamını seçmelisin.
> Proje için `Python 3 (Ilac Takip)` adlı özel bir kernel tanımlıysa onu seçmek en kolay yoldur.
> Farklı bir ortamdaysan notebook'un ilk hücresinde `import cv2` hatası alırsan: **Kernel → Change Kernel → Python 3** seç ve **Restart & Run All** yap.

### Android Tarafı

1. Android Studio'da `android-kotlin` klasörünü aç.
2. Gradle senkronizasyonunun bitmesini bekle.
3. Telefonu USB ile bağla (geliştirici seçenekleri + USB hata ayıklama açık) veya emülatör başlat.
4. **Run** ile uygulamayı çalıştır.

Uygulama açıldığında Python API adresini **otomatik olarak bulur** ve arka planda sessizce bağlanır: önce cihazda kayıtlı çalışan adres, sonra aynı Wi-Fi ağında UDP broadcast keşfi (5001 portu), ardından emülatör (`http://10.0.2.2:5000`) ve USB (`http://127.0.0.1:5000`) adresleri denenir; bulunamazsa 3 saniyede bir tekrar dener. Kullanıcının adres yazmasına gerek yoktur.

| Ortam | Nasıl bağlanır? |
|---|---|
| Aynı Wi-Fi'deki gerçek telefon | Uygulama UDP broadcast ile bilgisayarın LAN IP'sini kendisi bulur (bilgisayarda `python server.py` açık olmalı; Windows Güvenlik Duvarı'nda Python'a izin verilmeli) |
| USB ile gerçek telefon | Bilgisayarda `adb reverse tcp:5000 tcp:5000` çalıştır; uygulama `http://127.0.0.1:5000` adresini otomatik dener |
| Android Emülatör | `http://10.0.2.2:5000` otomatik denenir |

## Flask API Uç Noktaları

| Metot | Yol | Açıklama |
|---|---|---|
| `GET` | `/health` | Servis çalışıyor mu kontrolü |
| `POST` | `/analyze-box` | `image` alanı ile fotoğraf alır; OpenCV + OCR sonucu döner (`ilac_adi`, `guven`, `baskin_renk`, `tum_metinler`, `dosya_adi`, `onizleme_dosyasi`) |
| `GET` | `/medicines` | Kayıtlı ilaçları listeler |
| `POST` | `/medicines` | Yeni ilaç kaydeder (`ilac_adi`, `saatler`, `doz`, `not`, `dosya_adi`, `baskin_renk`) |
| `GET` | `/logs` | İlaç kullanım kayıtlarını listeler |
| `POST` | `/logs` | Kullanım kaydı ekler (`ilac_adi`, `planlanan_saat`, `durum`, `tarih`) — `durum`: `icildi`, `icilmedi`, `ertelendi` |
| `GET` | `/uploads/<dosya>` | Yüklenen fotoğrafı sunar |

### Render Üzerinde Genel Sunucu (telefonda internet ile çalışma)

Flask API, `Dockerfile` ve `render.yaml` ile Render üzerinde yayınlanabilir:

- Genel adres: `https://ilac-takip-api-sude.onrender.com`
- Render ücretsiz planı 512 MB RAM ve düşük CPU verir; 15 dakika hareketsizlikten sonra servis uyur, ilk istek 30-60 saniye sürebilir.
- Kalıcı veriler Render'da `/data` dizinindedir (`ILAC_DATA_DIR=/data`). Ücretsiz planda servis yeniden başlatılırsa bu dizin sıfırlanabilir; yerel `data/` klasöründeki demo verileri korunur. **Bu nedenle uygulama kullanım kayıtlarını önce telefonda saklar (`LocalLogStore`), raporlarda cihaz + sunucu kayıtlarını birleştirir ve bağlantı kurulunca yüklenmemiş kayıtları sunucuya otomatik gönderir.**
- Android uygulaması önce kayıtlı adresi, aynı Wi-Fi'deki yerel sunucuyu, emülatör/USB adreslerini dener; hiçbiri yoksa Render adresine otomatik bağlanır.

Render'da deploy etmek için GitHub deposundaki `render.yaml` Blueprint olarak kullanılır (Render Panel → **New + → Blueprint** → depoyu seç → **Apply**). Alternatif olarak depo kökündeki "Deploy to Render" bağlantısı kullanılabilir.

Veriler `python-goruntu-isleme/data/medicines.json` ve `data/logs.json` dosyalarında tutulur. Bu dosyalar ilk kayıt geldiğinde otomatik oluşur.

Ayrıca aynı Wi-Fi ağındaki Android uygulamasının sunucuyu otomatik bulabilmesi için Flask sunucusu UDP `5001` portunda keşif isteklerini yanıtlar (`ILAC_TAKIP_DISCOVER` → sunucu adresi ve `5000` portu). Bu, HTTP API'den ayrı bir yardımcı servistir.

## 1. Gün: Görüntü İşleme ve OCR

- `image_processor.py` içinde `analyze_image_file()` fotoğrafı okur ve şu adımları uygular:
  1. En-boy oranını koruyarak en fazla 1000 piksele yeniden boyutlandırma
  2. Gri tonlamaya çevirme
  3. CLAHE ile kontrast artırma + GaussianBlur ile gürültü azaltma
  4. Canny kenar tespiti
  5. Unsharp Mask ile OCR için keskinleştirme
  6. RapidOCR ile metin okuma ve en büyük fontlu geçerli ilaç adını seçme
  7. HSV uzayında baskın kutu rengini sınıflandırma
- 2x2 önizleme paneli üretilir: Orijinal, CLAHE, Canny Kenarlar, OCR Tespit.
- `01_goruntu_isleme_test.ipynb` adım adım görselleştirme ve Flask API testini içerir.

## 2. Gün: Android (Kotlin) Uygulaması

- **`MainActivity`**: Açılışta Python API'yi otomatik bulur ve bağlanır (bulamazsa belirli aralıklarla sessizce tekrar dener); krem–koyu lacivert sade arayüz, **Yeni İlaç Ekle** ve **Raporlar** kartları, ilaç sayacı ve kayıtlı ilaç listesi; bildirim ve tam alarm izni.
- **`AddMedicineActivity`**: Tek dokunuşla **İlaç Kutusunu Tara** butonu kamerayı açar ve fotoğraf çekilince `/analyze-box`'a gönderip OCR sonucunu ve kutu rengini otomatik doldurur; isteğe bağlı galeriden fotoğraf seçimi. **Çoklu hatırlatma saati**: kullanıcı saat ekleyip çıkarabilir (ör. 08:00 ve 20:00); ilaç hem `SharedPreferences`'a hem `/medicines`'a `saatler` listesiyle kaydedilir ve her saat için ayrı alarm kurulur.
- **`AlarmReceiver`**: Tetiklenen doz saatini (`extra_time`) alır, aynı saatin ertesi günkü alarmını otomatik kurar ve `AlarmSoundService`'i başlatır.
- **`AlarmSoundService`**: İlaç vakti geldiğinde ön plan servisi olarak çalışır; kullanıcı **İçtim / 15 Dk Ertele / İçilmedi** butonlarından birine basana kadar alarm sesini döngüde çalar. Fotoğraflı ve kalıcı (ongoing) bildirim gösterir; kilitli ekran için tam ekran uyarı (full-screen intent) kullanır. Bildirimde ilacın adı, dozu ve **hangi saat dozu** olduğu yazar.
- **`GrandmaAlertActivity`**: İlaç bilgisi + fotoğraf + ilgili doz saati, Türkçe TextToSpeech ile sesli hatırlatma; **İÇTİM / 15 Dk Ertele / İçmedim** butonları, alarm sesini durdurma. Seçim önce cihaza (`LocalLogStore`) kaydedilir, ardından `/logs`'a `planlanan_saat` ve tarihle gönderilir; sunucuya ulaşılamazsa kayıt cihazda kalır ve sonra yüklenir.
- **`ReportActivity`**: Uygulama içi **Haftalık / Aylık Kullanım Raporu** ekranı. Üstteki sekme ve ok butonlarıyla geçmiş haftalara ve geçmiş aylara gidilebilir. Cihazdaki kayıtlar anında gösterilir, sunucu erişilebilirse kayıtlar birleştirilir (çevrimdışıyken de rapor görüntülenebilir); ekrana geri dönüldüğünde rapor tazelenir. Aylık raporda **renkli takvim ızgarası** (mavi: tüm dozlar içildi, turuncu: ertelenen doz var, kırmızı: içilmeyen doz var, nötr: kayıt yok), güne dokununca **gün detayı** (saat, ilaç adı, durum), aylık hafta listesi ve haftaya dokununca haftalık rapora geçiş bulunur. Raporlar **doz bazlıdır**; aynı ilaç + gün + saat için birden fazla kayıt varsa (ör. ertelendi → içildi) en son kayıt geçerli sayılır. Özet kartı, ilaç bazında çubuklar, dikkat gerektiren durumlar ve Türkçe rapor cümleleri gösterilir.
- **`ReportPdfExporter`**: Görüntülenen haftalık/aylık raporu Android'in yerleşik `PdfDocument` altyapısıyla tasarımlı bir PDF'e dönüştürür (özet kartı, aylık takvim, ilaç bazlı çubuklar, dikkat gerektiren durumlar, dönem özeti). **Paylaş** butonuyla WhatsApp, e-posta, Drive vb. uygulamalara gönderilebilir.
- **`AlarmHelper`**: İlacın tüm saatleri için ayrı günlük alarm kurar/iptal eder; test alarmını seçilen doz saatiyle planlar. Uygulama açılışta kayıtlı ilaçların alarmlarını yeniden kurar; Android 12+ için tam alarm izni istenir.
- **`MedicineStorage`**: İlaç listesini (`time` + `times` alanlarıyla, eski kayıtlarla uyumlu) ve sunucu adresini cihazda saklar.
- **`LocalLogStore`**: Kullanım kayıtlarını (`ilac_adi`, `tarih`, `planlanan_saat`, `durum`) cihazda doz bazında saklar; yüklenmemiş kayıtları `syncPendingLogs` ile sunucuya gönderir.
- **`ApiClient`**: `checkHealth`, `discoverBaseUrl` (kayıtlı adres → UDP LAN keşfi → emülatör/USB → Render), `analyzeBox`, `registerMedicine` (tüm saatler), `sendLog` (planlanan saat ve tarih ile), `fetchLogs` çağrıları.

## 3. Gün: Kullanım Analizi ve Raporlama

### `usage_analyzer.py`

- **Veri yükleme:** `data/logs.json` içinde gerçek kayıt varsa onları kullanır. Yoksa son 7 günlük **demo veri** üretir (`data/demo_logs.json`, `data/demo_medicines.json`).
  - Demo kuralları: ALVERES her gün içilir, **Salı günü içilmez**; CIPRALEX her gün içilir, Cumartesi içilmez, Çarşamba ertelenir.
- **Haftalık özet:** İlaç başına planlanan, içildi, içilmedi, ertelendi sayıları ve kullanım oranı (`İçildi / Planlanan × 100`).
- **Günlük özet:** Gün başına toplam ve durum dağılımı.
- **Rapor cümleleri:** *"Salı günü (15.12.2026) ALVERES ilacı kullanılmadı."*, *"Çarşamba günü (16.12.2026) CIPRALEX ilacı ertelendi."* gibi Türkçe cümleler.
- **Grafikler:**
  - Kullanım oranı yatay çubuk grafiği
  - İçildi / İçilmedi / Ertelendi yığılmış çubuk grafiği
  - Haftalık gün–ilaç kullanım takvimi (yeşil: içildi, kırmızı: içilmedi, turuncu: ertelendi)

### `02_kullanim_analizi.ipynb`

1. Fotoğraftan OpenCV + OCR ile ilaç adını okur (`analyze_image_file`).
2. Kullanım verisini yükler (gerçek kayıt yoksa demo).
3. Haftalık ve günlük özet tablolarını gösterir.
4. Anlaşılır Türkçe rapor cümlelerini yazdırır.
5. Kullanım oranı grafiklerini çizer.
6. Fotoğraftan okunan ilaca özel raporu gösterir.
7. İsteğe bağlı olarak Flask API'deki kayıt sayısını kontrol eder.

> Not: **Ertelendi** kayıtları ayrı bir kategori olarak gösterilir; doğrudan "içilmedi" sayılmaz.

## Uçtan Uca Demo

### A) Telefon olmadan API üzerinden hızlı demo

`python-goruntu-isleme` klasöründe:

```powershell
python demo_uctan_uca.py
```

Bu betik Android uygulamasının yaptığı çağrıların aynısını sırayla yapar:
1. Flask API'yi başlatır / kontrol eder (`/health`).
2. Örnek ilaç kutusu fotoğrafını `/analyze-box`'a gönderir; OCR ile `ALVERES` okunur.
3. İlacı `/medicines`'a kaydeder.
4. Son 7 gün için `/logs`'a kullanım kayıtlarını gönderir (Salı günü `icilmedi`).
5. Kayıtları API'den çekip haftalık özet, rapor cümleleri ve grafik üretir (`data/demo_uctan_uca_grafik.png`).

### B) Android + Flask + Notebook ile gerçek uçtan uca demo

1. `python-goruntu-isleme` klasöründe Flask API'yi başlat:
   ```powershell
   python server.py
   ```
2. Telefonu USB ile bağla ve port yönlendirmesini yap:
   ```powershell
   adb reverse tcp:5000 tcp:5000
   ```
   (Wi-Fi ile bağlanacaksan aynı ağda olman yeterli; emülatör kullanıyorsan ayrıca bir şey yapmana gerek yok, uygulama adresi otomatik bulur.)
3. Android uygulamasını aç; uygulama açılışta Python API'yi arka planda sessizce otomatik bulur ve bağlanır. (Bulamazsa birkaç saniyede bir tekrar dener; Flask'ın açık olduğundan emin ol.)
4. Ana ekranda **Yeni İlaç Ekle** kartına dokun → **İlaç Kutusunu Tara** (tek buton) ile fotoğraf çek veya galeriden seç → ilaç adı ve kutu rengi otomatik dolsun → **Saat Ekle** ile birden fazla hatırlatma saati ekle (ör. 08:00 ve 20:00) → **Kaydet ve Hatırlatıcıyı Başlat**.
5. Ana ekranda ilaç kartına dokunarak **İlaç Ekranı**'nı aç (çoklu saatte sıradaki doz saati seçilir); hatırlatıcıyı denemek için kartın sağ üstündeki **⋮ → Hatırlatıcıyı Dene** menüsünü kullan. Açılan ekranda **İÇTİM / 15 Dk Ertele / İçmedim** seçeneklerinden birini işaretle. Bu durum ilgili doz saatiyle birlikte `/logs`'a kaydedilir.
6. Ana ekranda **Raporlar** kartına dokun → **Haftalık** veya **Aylık** sekmesini seç → ok butonlarıyla geçmiş haftalara/aylara git. Aylık raporda takvimde bir güne dokunarak gün detayını, listede bir haftaya dokunarak o haftanın haftalık raporunu aç. **Paylaş** butonuyla raporu PDF olarak gönder.
7. `02_kullanim_analizi.ipynb` defterini çalıştır. Artık `data/logs.json` içinde gerçek kayıt olduğu için defter otomatik olarak **gerçek verileri** kullanır ve rapor/grafikleri günceller.

### Verileri Sıfırlama

Gerçek kayıtları temizleyip tekrar demo moduna dönmek için `python-goruntu-isleme/data/` içindeki `medicines.json` ve `logs.json` dosyalarını silebilirsin. (Bu işlem kayıtlı ilaç ve kullanım geçmişini siler.)

## Geliştirme Takvimi

- **1. Gün:** Python OpenCV görüntü işleme boru hattı, OCR ilaç adı çıkarımı, Flask API ve test notebook'u — **tamamlandı**
- **2. Gün:** Android Kotlin mobil uygulama (kamera, API bağlantısı, saatli fotoğraflı bildirim, sesli hatırlatma) — **tamamlandı**
- **3. Gün:** Jupyter Notebook raporlama & grafik paneli, uçtan uca demo ve dokümantasyon — **tamamlandı**

## Sınırlamalar ve Notlar

- OCR doğruluğu fotoğrafın kalitesine ve kutu üzerindeki yazının okunabilirliğine bağlıdır; okunamazsa kullanıcı ilaç adını elle girebilir.
- Raporlama yalnızca ilaç adı ve kullanım durumları üzerinedir; tıbbi tanı veya tedavi bilgisi içermez.
- Android uygulaması sunucuya `usesCleartextTraffic` ile HTTP üzerinden bağlanır; bu yerel demo ortamı içindir.
