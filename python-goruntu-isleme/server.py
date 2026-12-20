"""Android Kotlin uygulaması ile Jupyter Notebook arasındaki Flask API sunucusu."""

from __future__ import annotations

import json
import os
import socket
import threading
import uuid
from datetime import datetime
from pathlib import Path
from typing import Any

from flask import Flask, jsonify, request, send_from_directory

from image_processor import analyze_image_file

BASE_DIR = Path(__file__).resolve().parent
# Azure App Service'te kalıcı disk /home'dir; yerelde proje içindeki data klasörü kullanılır.
DATA_DIR = Path(os.environ.get("ILAC_DATA_DIR", str(BASE_DIR / "data"))).resolve()
UPLOADS_DIR = DATA_DIR / "uploads"
PREVIEWS_DIR = DATA_DIR / "previews"
MEDICINES_FILE = DATA_DIR / "medicines.json"
LOGS_FILE = DATA_DIR / "logs.json"

for _dir in (DATA_DIR, UPLOADS_DIR, PREVIEWS_DIR):
    _dir.mkdir(parents=True, exist_ok=True)

app = Flask(__name__)


def _read_json(path: Path, default: Any) -> Any:
    if not path.exists():
        return default
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except json.JSONDecodeError:
        return default


def _write_json(path: Path, payload: Any) -> None:
    path.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")


@app.get("/health")
def health() -> Any:
    return jsonify({"status": "ok", "service": "ilac-goruntu-isleme-api"})


@app.post("/analyze-box")
def analyze_box() -> Any:
    if "image" not in request.files:
        return jsonify({"error": "İstek içinde 'image' dosyası bulunamadı."}), 400

    file = request.files["image"]
    if not file.filename:
        return jsonify({"error": "Boş dosya adı gönderildi."}), 400

    ext = Path(file.filename).suffix.lower() or ".jpg"
    if ext not in {".jpg", ".jpeg", ".png", ".webp"}:
        ext = ".jpg"

    image_id = uuid.uuid4().hex[:10]
    saved_filename = f"box_{image_id}{ext}"
    saved_path = UPLOADS_DIR / saved_filename
    preview_filename = f"preview_{image_id}.jpg"
    preview_path = PREVIEWS_DIR / preview_filename

    file.save(saved_path)

    try:
        result = analyze_image_file(saved_path, preview_output_path=preview_path)
    except Exception as exc:  # noqa: BLE001
        return jsonify({"error": f"Görüntü işleme hatası: {exc}"}), 500

    result["dosya_adi"] = saved_filename
    result["onizleme_dosyasi"] = preview_filename
    return jsonify(result)


@app.get("/medicines")
def list_medicines() -> Any:
    medicines = _read_json(MEDICINES_FILE, [])
    return jsonify({"medicines": medicines})


@app.post("/medicines")
def add_medicine() -> Any:
    body = request.get_json(silent=True) or {}
    name = str(body.get("ilac_adi", "")).strip()
    times = body.get("saatler", [])
    if not name or not isinstance(times, list) or not times:
        return jsonify({"error": "'ilac_adi' ve en az bir saat ('saatler') zorunludur."}), 400

    medicines = _read_json(MEDICINES_FILE, [])
    record = {
        "id": uuid.uuid4().hex[:8],
        "ilac_adi": name.upper(),
        "saatler": [str(t).strip() for t in times],
        "doz": str(body.get("doz", "1 Adet")).strip(),
        "not": str(body.get("not", "")).strip(),
        "dosya_adi": str(body.get("dosya_adi", "")).strip(),
        "baskin_renk": body.get("baskin_renk", {"ad": "Bilinmiyor", "hex": "#CCCCCC"}),
        "olusturma_tarihi": datetime.now().isoformat(timespec="seconds"),
    }
    medicines.append(record)
    _write_json(MEDICINES_FILE, medicines)
    return jsonify({"message": "İlaç kaydedildi.", "medicine": record}), 201


@app.get("/logs")
def list_logs() -> Any:
    logs = _read_json(LOGS_FILE, [])
    return jsonify({"logs": logs})


@app.post("/logs")
def add_log() -> Any:
    body = request.get_json(silent=True) or {}
    name = str(body.get("ilac_adi", "")).strip()
    status = str(body.get("durum", "")).strip().lower()
    if not name or status not in {"icildi", "icilmedi", "ertelendi"}:
        return (
            jsonify(
                {
                    "error": "'ilac_adi' zorunludur ve 'durum' ('icildi', 'icilmedi', 'ertelendi') olmalıdır."
                }
            ),
            400,
        )

    logs = _read_json(LOGS_FILE, [])
    entry = {
        "id": uuid.uuid4().hex[:8],
        "ilac_adi": name.upper(),
        "planlanan_saat": str(body.get("planlanan_saat", "")).strip(),
        "durum": status,
        "tarih": str(body.get("tarih", datetime.now().strftime("%Y-%m-%d"))).strip(),
        "kayit_zamani": datetime.now().isoformat(timespec="seconds"),
    }
    logs.append(entry)
    _write_json(LOGS_FILE, logs)
    return jsonify({"message": "Kullanım kaydı eklendi.", "log": entry}), 201


@app.get("/uploads/<path:filename>")
def serve_upload(filename: str) -> Any:
    return send_from_directory(UPLOADS_DIR, filename)


# --- Otomatik sunucu keşfi (aynı Wi-Fi ağındaki telefon için UDP broadcast) ---
DISCOVERY_PORT = 5001
DISCOVERY_MESSAGE = b"ILAC_TAKIP_DISCOVER"
DISCOVERY_REPLY = json.dumps(
    {"service": "ilac-goruntu-isleme-api", "port": 5000}
).encode("utf-8")


def _discovery_responder() -> None:
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind(("0.0.0.0", DISCOVERY_PORT))
    while True:
        try:
            data, addr = sock.recvfrom(256)
            if data.strip() == DISCOVERY_MESSAGE:
                sock.sendto(DISCOVERY_REPLY, addr)
        except OSError:
            continue


def start_discovery_responder() -> None:
    threading.Thread(target=_discovery_responder, daemon=True).start()


if __name__ == "__main__":
    start_discovery_responder()
    app.run(host="0.0.0.0", port=5000, debug=False)
