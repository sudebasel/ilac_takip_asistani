"""OpenCV ve RapidOCR kullanarak ilaç kutusu görüntüsünü işleyen modül."""

from __future__ import annotations

import re
from pathlib import Path
from typing import Any

import cv2
import numpy as np
from rapidocr_onnxruntime import RapidOCR

_OCR_ENGINE: RapidOCR | None = None

_IGNORED_KEYWORDS = {
    "mg",
    "ml",
    "mcg",
    "gr",
    "tablet",
    "kapsul",
    "kapsül",
    "film",
    "kapli",
    "kaplı",
    "draje",
    "surup",
    "şurup",
    "damla",
    "krem",
    "pomad",
    "jel",
    "sprey",
    "ampul",
    "flakon",
    "adet",
    "recete",
    "reçete",
    "eczane",
    "skt",
    "lot",
    "barkod",
    "oral",
    "kullanim",
    "kullanım",
    "icindir",
    "içindir",
}


def get_ocr_engine() -> RapidOCR:
    """RapidOCR motorunu tek seferlik başlatıp döndürür."""
    global _OCR_ENGINE
    if _OCR_ENGINE is None:
        _OCR_ENGINE = RapidOCR()
    return _OCR_ENGINE


def resize_max(image: np.ndarray, max_dim: int = 1000) -> np.ndarray:
    """Görüntüyü en-boy oranını koruyarak en fazla max_dim piksele ölçekler."""
    height, width = image.shape[:2]
    largest = max(height, width)
    if largest <= max_dim:
        return image.copy()
    scale = max_dim / float(largest)
    new_size = (int(width * scale), int(height * scale))
    return cv2.resize(image, new_size, interpolation=cv2.INTER_AREA)


def extract_dominant_color(bgr_image: np.ndarray) -> dict[str, str]:
    """Kutunun merkez bölgesindeki baskın rengi HSV uzayında sınıflandırır."""
    h, w = bgr_image.shape[:2]
    crop = bgr_image[int(h * 0.15) : int(h * 0.85), int(w * 0.15) : int(w * 0.85)]
    if crop.size == 0:
        crop = bgr_image

    hsv = cv2.cvtColor(crop, cv2.COLOR_BGR2HSV)
    # Çok koyu ve beyaz/nötr arka plan dışındaki renkli piksellere öncelik ver
    colorful_mask = (hsv[:, :, 1] > 45) & (hsv[:, :, 2] > 45)
    if np.count_nonzero(colorful_mask) > crop.shape[0] * crop.shape[1] * 0.08:
        pixels_hsv = hsv[colorful_mask]
        pixels_bgr = crop[colorful_mask]
    else:
        pixels_hsv = hsv.reshape(-1, 3)
        pixels_bgr = crop.reshape(-1, 3)

    mean_h = float(np.median(pixels_hsv[:, 0]))
    mean_s = float(np.median(pixels_hsv[:, 1]))
    mean_v = float(np.median(pixels_hsv[:, 2]))
    med_bgr = np.median(pixels_bgr, axis=0).astype(int)
    hex_color = f"#{med_bgr[2]:02X}{med_bgr[1]:02X}{med_bgr[0]:02X}"

    if mean_s < 40:
        if mean_v > 185:
            color_name = "Beyaz"
        elif mean_v < 70:
            color_name = "Siyah / Koyu"
        else:
            color_name = "Gri"
    elif mean_h < 10 or mean_h >= 165:
        color_name = "Kırmızı"
    elif mean_h < 22:
        color_name = "Turuncu"
    elif mean_h < 35:
        color_name = "Sarı"
    elif mean_h < 82:
        color_name = "Yeşil"
    elif mean_h < 128:
        color_name = "Mavi"
    else:
        color_name = "Mor / Pembe"

    return {"ad": color_name, "hex": hex_color}


def preprocess_steps(bgr_image: np.ndarray) -> dict[str, np.ndarray]:
    """OpenCV görüntü işleme adımlarını üretir."""
    resized = resize_max(bgr_image, max_dim=1000)
    gray = cv2.cvtColor(resized, cv2.COLOR_BGR2GRAY)

    # Kontrast artırma (CLAHE) ve gürültü azaltma
    clahe = cv2.createCLAHE(clipLimit=2.5, tileGridSize=(8, 8)).apply(gray)
    blurred = cv2.GaussianBlur(clahe, (3, 3), 0)

    # Canny kenar tespiti
    edges = cv2.Canny(blurred, 60, 180)

    # OCR için keskinleştirilmiş renkli görüntü (Unsharp Mask)
    gaussian = cv2.GaussianBlur(resized, (0, 0), 2.0)
    sharpened = cv2.addWeighted(resized, 1.45, gaussian, -0.45, 0)

    return {
        "original": resized,
        "gray": gray,
        "clahe": clahe,
        "edges": edges,
        "sharpened": sharpened,
    }


def _box_height(box: list[list[float]]) -> float:
    ys = [pt[1] for pt in box]
    return max(ys) - min(ys)


def _is_valid_name_candidate(text: str) -> bool:
    cleaned = text.strip()
    if len(cleaned) < 3:
        return False
    # Sadece rakam/sembol veya barkod benzeri ifadeleri ele
    letters = re.findall(r"[A-Za-zÇĞİÖŞÜçğıöşü]", cleaned)
    if len(letters) < 3:
        return False
    tokens = {t.lower() for t in re.findall(r"[A-Za-zÇĞİÖŞÜçğıöşü]+", cleaned)}
    if tokens and tokens.issubset(_IGNORED_KEYWORDS):
        return False
    # "30 mg", "28 tablet" gibi ifadeleri ele
    if re.match(r"^\d+\s*(mg|ml|mcg|gr|g|adet|tb|tablet|kapsül|kapsul)\b", cleaned, re.I):
        return False
    return True


def _clean_medicine_title(text: str) -> str:
    # Yanındaki "10 mg", "30 kapsül" gibi ekleri temizleyip marka adını bırak
    cleaned = re.sub(
        r"\b\d+\s*(mg|ml|mcg|gr|g|adet|tb|tablet|kapsül|kapsul)\b",
        "",
        text,
        flags=re.IGNORECASE,
    )
    cleaned = re.sub(r"[^A-Za-zÇĞİÖŞÜçğıöşü0-9\s\-+]", " ", cleaned)
    cleaned = re.sub(r"\s+", " ", cleaned).strip()
    return cleaned.upper() if cleaned else text.strip().upper()


def select_medicine_name(ocr_items: list[Any]) -> tuple[str, float, list[dict[str, Any]]]:
    """OCR çıktılarından en büyük fontlu ilaç adını seçer."""
    parsed: list[dict[str, Any]] = []
    best_name = "Bilinmeyen İlaç"
    best_score = -1.0
    best_conf = 0.0

    for item in ocr_items or []:
        box, text, conf = item[0], str(item[1]).strip(), float(item[2])
        height = _box_height(box)
        parsed.append({"metin": text, "guven": round(conf, 3), "yukseklik": round(height, 1)})

        if _is_valid_name_candidate(text):
            cleaned = _clean_medicine_title(text)
            if len(cleaned) < 3:
                continue
            # Büyük punto + yüksek güven skoruna öncelik ver
            score = height * (0.5 + conf)
            if score > best_score:
                best_score = score
                best_name = cleaned
                best_conf = conf

    if best_score < 0 and parsed:
        # Hiçbiri filtreyi geçemezse en yüksek güvenli ilk uzun metni al
        fallback = max(parsed, key=lambda x: x["yukseklik"] * x["guven"])
        best_name = _clean_medicine_title(fallback["metin"])
        best_conf = fallback["guven"]

    return best_name, round(best_conf, 3), parsed


def draw_annotated_result(
    bgr_image: np.ndarray,
    ocr_items: list[Any],
    medicine_name: str,
) -> np.ndarray:
    """Tespit edilen metin kutularını ve ilaç adını görselin üzerine çizer."""
    annotated = bgr_image.copy()
    for item in ocr_items or []:
        box = np.array(item[0], dtype=np.int32)
        cv2.polylines(annotated, [box], isClosed=True, color=(0, 210, 90), thickness=2)

    cv2.rectangle(annotated, (0, 0), (annotated.shape[1], 48), (20, 120, 60), -1)
    cv2.putText(
        annotated,
        f"ILAC: {medicine_name}",
        (14, 33),
        cv2.FONT_HERSHEY_SIMPLEX,
        0.9,
        (255, 255, 255),
        2,
        cv2.LINE_AA,
    )
    return annotated


def build_pipeline_grid(steps: dict[str, np.ndarray], annotated: np.ndarray) -> np.ndarray:
    """Orijinal, CLAHE, Canny Kenarlar ve OCR sonucunu 2x2 görsel panelde birleştirir."""
    target_w, target_h = 480, 320

    def _fit(img: np.ndarray, title: str) -> np.ndarray:
        if len(img.shape) == 2:
            img = cv2.cvtColor(img, cv2.COLOR_GRAY2BGR)
        panel = cv2.resize(img, (target_w, target_h), interpolation=cv2.INTER_AREA)
        cv2.rectangle(panel, (0, 0), (target_w, 28), (30, 30, 30), -1)
        cv2.putText(panel, title, (10, 20), cv2.FONT_HERSHEY_SIMPLEX, 0.58, (255, 255, 255), 1, cv2.LINE_AA)
        return panel

    top_row = np.hstack([_fit(steps["original"], "1. Orijinal"), _fit(steps["clahe"], "2. CLAHE Kontrast")])
    bottom_row = np.hstack([_fit(steps["edges"], "3. Canny Kenar Tespiti"), _fit(annotated, "4. OCR Tespit")])
    return np.vstack([top_row, bottom_row])


def analyze_image_file(
    image_path: str | Path,
    preview_output_path: str | Path | None = None,
) -> dict[str, Any]:
    """Dosya yolundan ilaç kutusunu analiz eder."""
    raw_bytes = Path(image_path).read_bytes()
    np_buf = np.frombuffer(raw_bytes, dtype=np.uint8)
    bgr = cv2.imdecode(np_buf, cv2.IMREAD_COLOR)
    if bgr is None:
        raise ValueError(f"Görüntü okunamadı: {image_path}")

    steps = preprocess_steps(bgr)
    dominant_color = extract_dominant_color(steps["original"])

    ocr = get_ocr_engine()
    ocr_items, _ = ocr(steps["sharpened"])

    # Eğer keskinleştirilmiş renkli görüntüde sonuç zayıfsa CLAHE üzerinden tekrar dene
    if not ocr_items:
        clahe_bgr = cv2.cvtColor(steps["clahe"], cv2.COLOR_GRAY2BGR)
        ocr_items, _ = ocr(clahe_bgr)

    medicine_name, confidence, texts = select_medicine_name(ocr_items)
    annotated = draw_annotated_result(steps["original"], ocr_items, medicine_name)

    if preview_output_path is not None:
        grid = build_pipeline_grid(steps, annotated)
        out_path = Path(preview_output_path)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        ok, encoded = cv2.imencode(".jpg", grid)
        if ok:
            out_path.write_bytes(encoded.tobytes())

    return {
        "ilac_adi": medicine_name,
        "guven": confidence,
        "baskin_renk": dominant_color,
        "tum_metinler": texts,
    }
