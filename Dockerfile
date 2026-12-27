FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DEFAULT_TIMEOUT=120 \
    PIP_RETRIES=10 \
    OPENVINO_TELEMETRY_OPTOUT=1

# OpenCV needs these runtime libraries even when the detector is run headlessly.
# ffmpeg and the VA-API drivers decode video on Intel and AMD graphics chips.
RUN apt-get update \
    && apt-get install -y --no-install-recommends libglib2.0-0 libgl1 ffmpeg mesa-va-drivers \
    && if [ "$(dpkg --print-architecture)" = amd64 ]; then \
         apt-get install -y --no-install-recommends intel-media-va-driver i965-va-driver; fi \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY requirements.txt ./
# Detection runs on the CPU, so install the CPU-only PyTorch first. The default
# build would pull several GB of NVIDIA libraries that are never used.
RUN pip install --no-cache-dir torch torchvision --index-url https://download.pytorch.org/whl/cpu
RUN pip install --no-cache-dir -r requirements.txt

COPY main.py ./
COPY person_detection ./person_detection

CMD ["python", "-u", "main.py"]
