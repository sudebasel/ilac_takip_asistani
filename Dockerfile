FROM python:3.12-slim

ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    ILAC_DATA_DIR=/data

WORKDIR /app

# OpenCV ve OCR için gerekli sistem kütüphaneleri
RUN apt-get update && apt-get install -y --no-install-recommends \
    libgl1 \
    libglib2.0-0 \
    && rm -rf /var/lib/apt/lists/*

COPY python-goruntu-isleme/requirements-server.txt ./requirements.txt
RUN pip install --no-cache-dir -r requirements.txt

COPY python-goruntu-isleme/server.py python-goruntu-isleme/image_processor.py ./

RUN mkdir -p /data/uploads /data/previews

EXPOSE 8000

# Render PORT ortam değişkenini kendisi verir; yerelde 8000 kullanılır.
CMD gunicorn --bind 0.0.0.0:${PORT:-8000} --timeout 600 --workers 1 --threads 2 server:app
