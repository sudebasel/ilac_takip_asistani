"""3. Gün uçtan uca demo betiği.

Android uygulamasının Flask API'ye yaptığı çağrıların aynısını sırayla yapar:
1. /health          -> API çalışıyor mu?
2. /analyze-box     -> örnek ilaç kutusu fotoğrafını OpenCV + OCR ile analiz eder.
3. /medicines       -> okunan ilacı kaydeder.
4. /logs            -> son 7 gün için kullanım kayıtlarını gönderir (bir Salı günü "icilmedi").
5. /logs (GET)      -> kayıtları çeker ve haftalık rapor + grafik üretir.

Çalıştırma (python-goruntu-isleme klasöründe):
    python demo_uctan_uca.py
"""

from __future__ import annotations

import threading
import time
from datetime import date, timedelta
from pathlib import Path

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt
import requests

from server import app
from usage_analyzer import (
    haftalik_ozet,
    ilac_ozet_cumleleri,
    prepare_logs_dataframe,
    rapor_cumleleri,
    plot_haftalik_matris,
    plot_kullanim_orani,
)

BASE_URL = "http://127.0.0.1:5000"
BASE_DIR = Path(__file__).resolve().parent
SAMPLE_IMAGE = BASE_DIR / "data" / "samples" / "alveres_ornek.png"
CHART_OUTPUT = BASE_DIR / "data" / "demo_uctan_uca_grafik.png"


def sunucu_calisiyor_mu() -> bool:
    try:
        yanit = requests.get(f"{BASE_URL}/health", timeout=2)
        return yanit.status_code == 200
    except requests.RequestException:
        return False


def sunucuyu_arka_planda_baslat() -> None:
    thread = threading.Thread(
        target=lambda: app.run(host="127.0.0.1", port=5000, debug=False, use_reloader=False),
        daemon=True,
    )
    thread.start()
    for _ in range(20):
        if sunucu_calisiyor_mu():
            return
        time.sleep(0.3)
    raise RuntimeError("Flask API başlatılamadı. 5000 portu başka bir uygulama tarafından kullanılıyor olabilir.")


def main() -> None:
    if not sunucu_calisiyor_mu():
        print("Flask API başlatılıyor...")
        sunucuyu_arka_planda_baslat()
    else:
        print("Flask API zaten çalışıyor.")

    print("\n[1/5] Sağlık kontrolü")
    print("  ", requests.get(f"{BASE_URL}/health", timeout=5).json())

    print("\n[2/5] Fotoğraf analizi (/analyze-box)")
    if not SAMPLE_IMAGE.exists():
        raise FileNotFoundError(f"Örnek görsel bulunamadı: {SAMPLE_IMAGE}")
    with open(SAMPLE_IMAGE, "rb") as f:
        yanit = requests.post(
            f"{BASE_URL}/analyze-box",
            files={"image": (SAMPLE_IMAGE.name, f, "image/png")},
            timeout=60,
        )
    yanit.raise_for_status()
    analiz = yanit.json()
    ilac_adi = analiz["ilac_adi"]
    print(f"   Okunan ilaç adı : {ilac_adi}")
    print(f"   OCR güveni      : {analiz['guven']}")
    print(f"   Baskın renk     : {analiz['baskin_renk']['ad']} ({analiz['baskin_renk']['hex']})")
    print(f"   Önizleme dosyası: {analiz['onizleme_dosyasi']}")

    print("\n[3/5] İlaç kaydı (/medicines)")
    ilac_kaydi = {
        "ilac_adi": ilac_adi,
        "saatler": ["08:00"],
        "doz": "1 Adet",
        "not": "Demo kaydı",
        "dosya_adi": analiz.get("dosya_adi", ""),
        "baskin_renk": analiz["baskin_renk"],
    }
    kayit_yaniti = requests.post(f"{BASE_URL}/medicines", json=ilac_kaydi, timeout=10)
    kayit_yaniti.raise_for_status()
    print("  ", kayit_yaniti.json()["message"])

    print("\n[4/5] Son 7 günlük kullanım kayıtları gönderiliyor (/logs)")
    bugun = date.today()
    gonderilen = 0
    for offset in range(6, -1, -1):
        gun = bugun - timedelta(days=offset)
        durum = "icilmedi" if gun.weekday() == 1 else "icildi"  # Salı günleri içilmedi
        log_yaniti = requests.post(
            f"{BASE_URL}/logs",
            json={
                "ilac_adi": ilac_adi,
                "planlanan_saat": "08:00",
                "durum": durum,
                "tarih": gun.isoformat(),
            },
            timeout=10,
        )
        log_yaniti.raise_for_status()
        gonderilen += 1
    print(f"   {gonderilen} kayıt gönderildi.")

    print("\n[5/5] Kayıtlar API'den çekiliyor ve rapor üretiliyor")
    tum_loglar = requests.get(f"{BASE_URL}/logs", timeout=10).json().get("logs", [])
    logs_df = prepare_logs_dataframe(tum_loglar)
    print(f"   Sunucudaki toplam kayıt: {len(logs_df)}")

    haftalik_df = haftalik_ozet(logs_df)
    print("\n   HAFTALIK ÖZET")
    print(haftalik_df.to_string(index=False))

    print("\n   RAPOR CÜMLELERİ")
    for cumle in ilac_ozet_cumleleri(haftalik_df):
        print("   •", cumle)
    for cumle in rapor_cumleleri(logs_df):
        print("   •", cumle)

    fig, axes = plt.subplots(1, 2, figsize=(13, 4))
    plot_kullanim_orani(haftalik_df, axes[0])
    plot_haftalik_matris(logs_df, axes[1])
    plt.tight_layout()
    fig.savefig(CHART_OUTPUT, bbox_inches="tight")
    plt.close(fig)
    print(f"\n   Grafik kaydedildi: {CHART_OUTPUT}")
    print("\nUÇTAN UCA DEMO BAŞARIYLA TAMAMLANDI!")


if __name__ == "__main__":
    main()
