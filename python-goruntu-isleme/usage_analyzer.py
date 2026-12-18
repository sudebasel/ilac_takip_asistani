"""3. Gün: İlaç kullanım geçmişi analizi ve raporlama modülü.

Bu modül:
- Flask API'nin kaydettiği ilaç ve kullanım loglarını okur.
- Gerçek kayıt yoksa sunum için son 7 günlük örnek (demo) veri üretir.
- Günlük ve haftalık özet tabloları, Türkçe rapor cümleleri ve grafik verileri üretir.
"""

from __future__ import annotations

from datetime import date, datetime, timedelta
from pathlib import Path
from typing import Any

import matplotlib.pyplot as plt
import pandas as pd

BASE_DIR = Path(__file__).resolve().parent
DATA_DIR = BASE_DIR / "data"
MEDICINES_FILE = DATA_DIR / "medicines.json"
LOGS_FILE = DATA_DIR / "logs.json"
DEMO_MEDICINES_FILE = DATA_DIR / "demo_medicines.json"
DEMO_LOGS_FILE = DATA_DIR / "demo_logs.json"

GUN_ADLARI = {
    0: "Pazartesi",
    1: "Salı",
    2: "Çarşamba",
    3: "Perşembe",
    4: "Cuma",
    5: "Cumartesi",
    6: "Pazar",
}

DURUM_ETIKETLERI = {
    "icildi": "İçildi",
    "icilmedi": "İçilmedi",
    "ertelendi": "Ertelendi",
}

DURUM_RENKLERI = {
    "İçildi": "#2E7D32",
    "İçilmedi": "#C62828",
    "Ertelendi": "#EF6C00",
}

DEMO_ILACLAR = [
    {
        "id": "demo-alveres",
        "ilac_adi": "ALVERES",
        "saatler": ["08:00"],
        "doz": "1 Adet",
        "not": "Sabah aç karnına",
        "baskin_renk": {"ad": "Mavi", "hex": "#1A5FA5"},
    },
    {
        "id": "demo-cipralex",
        "ilac_adi": "CIPRALEX",
        "saatler": ["20:00"],
        "doz": "1 Adet",
        "not": "Akşam yemekten sonra",
        "baskin_renk": {"ad": "Yeşil", "hex": "#2D8255"},
    },
]


def gun_adi(tarih: date) -> str:
    """Tarihin Türkçe gün adını döndürür."""
    return GUN_ADLARI[tarih.weekday()]


def _read_json(path: Path) -> list[dict[str, Any]]:
    import json

    if not path.exists():
        return []
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        return data if isinstance(data, list) else []
    except (json.JSONDecodeError, OSError):
        return []


def _write_json(path: Path, payload: list[dict[str, Any]]) -> None:
    import json

    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")


def generate_demo_data(
    reference_date: date | None = None,
    days: int = 7,
) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    """Son 7 gün için tutarlı örnek ilaç ve kullanım kayıtları üretir.

    Kurallar:
    - ALVERES her gün içilir, sadece Salı günü içilmez.
    - CIPRALEX her gün içilir; Cumartesi içilmez, Çarşamba ertelenir.
    """
    ref = reference_date or date.today()
    dates = [ref - timedelta(days=offset) for offset in range(days - 1, -1, -1)]

    medicines = [dict(item) for item in DEMO_ILACLAR]
    logs: list[dict[str, Any]] = []
    counter = 1

    for day in dates:
        weekday = day.weekday()

        # ALVERES: Salı günleri kullanılmadı
        alveres_durum = "icilmedi" if weekday == 1 else "icildi"
        logs.append(
            {
                "id": f"demo-{counter:03d}",
                "ilac_adi": "ALVERES",
                "planlanan_saat": "08:00",
                "durum": alveres_durum,
                "tarih": day.isoformat(),
                "kayit_zamani": f"{day.isoformat()}T08:05:00",
            }
        )
        counter += 1

        # CIPRALEX: Cumartesi kullanılmadı, Çarşamba ertelendi
        if weekday == 5:
            cipralex_durum = "icilmedi"
        elif weekday == 2:
            cipralex_durum = "ertelendi"
        else:
            cipralex_durum = "icildi"

        logs.append(
            {
                "id": f"demo-{counter:03d}",
                "ilac_adi": "CIPRALEX",
                "planlanan_saat": "20:00",
                "durum": cipralex_durum,
                "tarih": day.isoformat(),
                "kayit_zamani": f"{day.isoformat()}T20:10:00",
            }
        )
        counter += 1

    return medicines, logs


def load_analysis_data(
    reference_date: date | None = None,
) -> tuple[pd.DataFrame, pd.DataFrame, str]:
    """Analiz için ilaç ve log verisini yükler.

    Gerçek log varsa onu kullanır; yoksa demo veri üretip data/demo_*.json
    dosyalarına kaydeder.

    Dönüş: (medicines_df, logs_df, kaynak) ; kaynak: "gercek" veya "demo"
    """
    real_medicines = _read_json(MEDICINES_FILE)
    real_logs = _read_json(LOGS_FILE)

    if real_logs:
        source = "gercek"
        medicines_raw = real_medicines
        logs_raw = real_logs
    else:
        source = "demo"
        medicines_raw, logs_raw = generate_demo_data(reference_date=reference_date)
        _write_json(DEMO_MEDICINES_FILE, medicines_raw)
        _write_json(DEMO_LOGS_FILE, logs_raw)

    medicines_df = pd.DataFrame(medicines_raw)
    logs_df = prepare_logs_dataframe(logs_raw)
    return medicines_df, logs_df, source


def prepare_logs_dataframe(logs: list[dict[str, Any]]) -> pd.DataFrame:
    """Ham log listesini analize uygun DataFrame'e dönüştürür."""
    if not logs:
        return pd.DataFrame(
            columns=["tarih", "gun", "ilac_adi", "planlanan_saat", "durum", "durum_etiketi"]
        )

    df = pd.DataFrame(logs).copy()
    df["ilac_adi"] = df["ilac_adi"].astype(str).str.strip().str.upper()
    if "planlanan_saat" not in df.columns:
        df["planlanan_saat"] = ""
    df["planlanan_saat"] = df["planlanan_saat"].fillna("").astype(str)
    df["durum"] = df["durum"].astype(str).str.strip().str.lower()
    df["tarih"] = pd.to_datetime(df["tarih"], errors="coerce").dt.date
    df = df.dropna(subset=["tarih"]).copy()
    df["gun"] = df["tarih"].apply(lambda d: gun_adi(d))
    df["durum_etiketi"] = df["durum"].map(DURUM_ETIKETLERI).fillna(df["durum"])
    df = df.sort_values(["tarih", "planlanan_saat", "ilac_adi"]).reset_index(drop=True)
    return df


def haftalik_ozet(logs_df: pd.DataFrame) -> pd.DataFrame:
    """İlaç bazında haftalık kullanım özeti üretir."""
    if logs_df.empty:
        return pd.DataFrame(
            columns=["ilac_adi", "planlanan", "icildi", "icilmedi", "ertelendi", "kullanim_orani"]
        )

    grouped = logs_df.groupby("ilac_adi")
    summary = pd.DataFrame(
        {
            "planlanan": grouped.size(),
            "icildi": grouped["durum"].apply(lambda s: (s == "icildi").sum()),
            "icilmedi": grouped["durum"].apply(lambda s: (s == "icilmedi").sum()),
            "ertelendi": grouped["durum"].apply(lambda s: (s == "ertelendi").sum()),
        }
    ).reset_index()
    summary["kullanim_orani"] = (
        summary["icildi"] / summary["planlanan"] * 100
    ).round(1)
    return summary.sort_values("ilac_adi").reset_index(drop=True)


def gunluk_ozet(logs_df: pd.DataFrame) -> pd.DataFrame:
    """Gün bazında kullanım özeti üretir."""
    if logs_df.empty:
        return pd.DataFrame(
            columns=["tarih", "gun", "planlanan", "icildi", "icilmedi", "ertelendi"]
        )

    grouped = logs_df.groupby(["tarih", "gun"])
    summary = pd.DataFrame(
        {
            "planlanan": grouped.size(),
            "icildi": grouped["durum"].apply(lambda s: (s == "icildi").sum()),
            "icilmedi": grouped["durum"].apply(lambda s: (s == "icilmedi").sum()),
            "ertelendi": grouped["durum"].apply(lambda s: (s == "ertelendi").sum()),
        }
    ).reset_index()
    return summary.sort_values("tarih").reset_index(drop=True)


def rapor_cumleleri(logs_df: pd.DataFrame) -> list[str]:
    """Kullanılmayan ve ertelenen ilaçlar için anlaşılır Türkçe cümleler üretir."""
    if logs_df.empty:
        return []

    sentences: list[str] = []
    problems = logs_df[logs_df["durum"].isin(["icilmedi", "ertelendi"])]
    for _, row in problems.iterrows():
        tarih_str = row["tarih"].strftime("%d.%m.%Y")
        if row["durum"] == "icilmedi":
            sentences.append(
                f"{row['gun']} günü ({tarih_str}) {row['ilac_adi']} ilacı kullanılmadı."
            )
        else:
            sentences.append(
                f"{row['gun']} günü ({tarih_str}) {row['ilac_adi']} ilacı ertelendi."
            )
    return sentences


def ilac_ozet_cumleleri(haftalik_df: pd.DataFrame) -> list[str]:
    """Her ilaç için haftalık durum cümlesi üretir."""
    sentences: list[str] = []
    for _, row in haftalik_df.iterrows():
        cumle = (
            f"{row['ilac_adi']} ilacı bu hafta {int(row['icildi'])}/{int(row['planlanan'])} "
            f"kez kullanıldı (kullanım oranı %{row['kullanim_orani']})."
        )
        if row["icilmedi"] > 0:
            cumle += f" {int(row['icilmedi'])} kez kullanılmadı."
        if row["ertelendi"] > 0:
            cumle += f" {int(row['ertelendi'])} kez ertelendi."
        sentences.append(cumle)
    return sentences


def ilaca_gore_filtrele(logs_df: pd.DataFrame, ilac_adi: str) -> pd.DataFrame:
    """Fotoğraftan okunan ilaç adına göre logları filtreler."""
    hedef = ilac_adi.strip().upper()
    if logs_df.empty:
        return logs_df
    return logs_df[logs_df["ilac_adi"].str.upper() == hedef].reset_index(drop=True)


def plot_kullanim_orani(haftalik_df: pd.DataFrame, ax: plt.Axes | None = None) -> plt.Axes:
    """İlaç bazında kullanım oranını yatay çubuk grafik olarak çizer."""
    if ax is None:
        _, ax = plt.subplots(figsize=(8, 4))

    if haftalik_df.empty:
        ax.text(0.5, 0.5, "Gösterilecek veri yok", ha="center", va="center")
        ax.axis("off")
        return ax

    colors = ["#2E7D32" if rate >= 80 else "#EF6C00" if rate >= 50 else "#C62828" for rate in haftalik_df["kullanim_orani"]]
    bars = ax.barh(haftalik_df["ilac_adi"], haftalik_df["kullanim_orani"], color=colors)
    ax.set_xlim(0, 100)
    ax.set_xlabel("Kullanım Oranı (%)")
    ax.set_title("İlaç Kullanım Oranları")
    ax.grid(axis="x", alpha=0.3)
    for bar, rate in zip(bars, haftalik_df["kullanim_orani"]):
        ax.text(
            min(rate + 2, 96),
            bar.get_y() + bar.get_height() / 2,
            f"%{rate:.1f}",
            va="center",
            fontsize=10,
            fontweight="bold",
        )
    return ax


def plot_durum_dagilimi(haftalik_df: pd.DataFrame, ax: plt.Axes | None = None) -> plt.Axes:
    """İlaç bazında içildi/içilmedi/ertelendi sayılarını yığılmış çubukla çizer."""
    if ax is None:
        _, ax = plt.subplots(figsize=(8, 4))

    if haftalik_df.empty:
        ax.text(0.5, 0.5, "Gösterilecek veri yok", ha="center", va="center")
        ax.axis("off")
        return ax

    ilaclar = haftalik_df["ilac_adi"].tolist()
    icildi = haftalik_df["icildi"].tolist()
    icilmedi = haftalik_df["icilmedi"].tolist()
    ertelendi = haftalik_df["ertelendi"].tolist()

    ax.bar(ilaclar, icildi, label="İçildi", color=DURUM_RENKLERI["İçildi"])
    ax.bar(
        ilaclar,
        icilmedi,
        bottom=icildi,
        label="İçilmedi",
        color=DURUM_RENKLERI["İçilmedi"],
    )
    bottom_ertelendi = [a + b for a, b in zip(icildi, icilmedi)]
    ax.bar(
        ilaclar,
        ertelendi,
        bottom=bottom_ertelendi,
        label="Ertelendi",
        color=DURUM_RENKLERI["Ertelendi"],
    )
    ax.set_ylabel("Gün Sayısı")
    ax.set_title("İlaç Kullanım Durumu Dağılımı")
    ax.legend(loc="upper right")
    ax.grid(axis="y", alpha=0.3)
    return ax


def plot_haftalik_matris(logs_df: pd.DataFrame, ax: plt.Axes | None = None) -> plt.Axes:
    """Haftalık gün x ilaç durum matrisini renkli tablo olarak çizer."""
    if ax is None:
        _, ax = plt.subplots(figsize=(10, 3.5))

    if logs_df.empty:
        ax.text(0.5, 0.5, "Gösterilecek veri yok", ha="center", va="center")
        ax.axis("off")
        return ax

    from matplotlib.colors import ListedColormap
    from matplotlib.patches import Patch

    ilaclar = sorted(logs_df["ilac_adi"].unique())
    tarihler = sorted(logs_df["tarih"].unique())
    kolon_etiketleri = [
        f"{gun_adi(t)}\n{t.strftime('%d.%m')}" for t in tarihler
    ]

    kod_haritasi = {"icilmedi": 0, "ertelendi": 1, "icildi": 2}
    matris = [[-1 for _ in tarihler] for _ in ilaclar]
    for _, row in logs_df.iterrows():
        i = ilaclar.index(row["ilac_adi"])
        j = tarihler.index(row["tarih"])
        matris[i][j] = kod_haritasi.get(row["durum"], -1)

    # -1 (veri yok) için gri, 0 kırmızı, 1 turuncu, 2 yeşil
    cmap = ListedColormap(["#C62828", "#EF6C00", "#2E7D32"])
    import numpy as np

    arr = np.array(matris)
    masked = np.ma.masked_where(arr < 0, arr)
    cmap.set_bad("#BDBDBD")
    ax.imshow(masked, cmap=cmap, vmin=0, vmax=2, aspect="auto")

    ax.set_xticks(range(len(kolon_etiketleri)))
    ax.set_xticklabels(kolon_etiketleri, fontsize=9)
    ax.set_yticks(range(len(ilaclar)))
    ax.set_yticklabels(ilaclar)
    ax.set_title("Haftalık İlaç Kullanım Takvimi")

    for i in range(len(ilaclar)):
        for j in range(len(tarihler)):
            kod = matris[i][j]
            if kod == 2:
                ax.text(j, i, "✓", ha="center", va="center", color="white", fontsize=14, fontweight="bold")
            elif kod == 0:
                ax.text(j, i, "✗", ha="center", va="center", color="white", fontsize=14, fontweight="bold")
            elif kod == 1:
                ax.text(j, i, "E", ha="center", va="center", color="white", fontsize=12, fontweight="bold")

    legend_items = [
        Patch(facecolor=DURUM_RENKLERI["İçildi"], label="İçildi"),
        Patch(facecolor=DURUM_RENKLERI["İçilmedi"], label="İçilmedi"),
        Patch(facecolor=DURUM_RENKLERI["Ertelendi"], label="Ertelendi"),
    ]
    ax.legend(handles=legend_items, loc="upper center", bbox_to_anchor=(0.5, -0.25), ncol=3, frameon=False)
    ax.tick_params(length=0)
    return ax
