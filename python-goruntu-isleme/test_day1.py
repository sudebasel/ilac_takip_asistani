"""1. Gün doğrulama betiği: OpenCV + RapidOCR ve Flask API uçtan uca testi."""

from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

from image_processor import analyze_image_file
from server import app

SAMPLES_DIR = Path(__file__).resolve().parent / "data" / "samples"
SAMPLES_DIR.mkdir(parents=True, exist_ok=True)


def create_sample_box(filename: str, brand: str, subtext: str, bg_rgb: tuple[int, int, int]) -> Path:
    img = Image.new("RGB", (640, 400), bg_rgb)
    draw = ImageDraw.Draw(img)
    draw.rectangle([20, 20, 620, 380], outline=(40, 40, 40), width=4)
    draw.rectangle([20, 290, 620, 380], fill=(245, 245, 245))
    try:
        big_font = ImageFont.truetype("arialbd.ttf", 68)
        small_font = ImageFont.truetype("arial.ttf", 28)
    except OSError:
        big_font = ImageFont.load_default()
        small_font = ImageFont.load_default()
    draw.text((60, 110), brand, fill=(255, 255, 255), font=big_font)
    draw.text((60, 315), subtext, fill=(40, 40, 40), font=small_font)
    out = SAMPLES_DIR / filename
    img.save(out)
    return out


def main() -> None:
    alveres_path = create_sample_box("alveres_ornek.png", "ALVERES", "30 Kapsul - 60 mg", (26, 95, 165))
    cipralex_path = create_sample_box("cipralex_ornek.png", "CIPRALEX", "28 Film Tablet - 10 mg", (45, 130, 85))

    res1 = analyze_image_file(alveres_path, preview_output_path=SAMPLES_DIR / "alveres_onizleme.jpg")
    print("Doğrudan Analiz (Alveres):", res1)
    assert "ALVERES" in res1["ilac_adi"], f"Beklenen ALVERES, gelen: {res1['ilac_adi']}"

    client = app.test_client()
    health = client.get("/health")
    assert health.status_code == 200, health.data

    with open(cipralex_path, "rb") as f:
        resp = client.post("/analyze-box", data={"image": (f, "cipralex_ornek.png")}, content_type="multipart/form-data")
    assert resp.status_code == 200, resp.data
    payload = resp.get_json()
    print("Flask /analyze-box (Cipralex):", payload)
    assert "CIPRALEX" in payload["ilac_adi"], f"Beklenen CIPRALEX, gelen: {payload['ilac_adi']}"
    print("TÜM 1. GÜN TESTLERİ BAŞARIYLA GEÇTİ!")


if __name__ == "__main__":
    main()
