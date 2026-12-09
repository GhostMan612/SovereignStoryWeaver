# WO-010: stateless Cloud Run container for the metered proxy.
# Build from the REPOSITORY ROOT (the proxy reads manifests/voice_profiles.json):
#   docker build -f proxy/Dockerfile -t storyweaver-proxy .
# Zero secrets in the image: everything comes from env vars / Secret Manager.
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1

WORKDIR /app

COPY proxy/requirements.txt ./requirements.txt
RUN pip install --no-cache-dir -r requirements.txt

COPY proxy/app ./app
COPY manifests/voice_profiles.json ./manifests/voice_profiles.json

# Cloud Run injects PORT (default 8080).
EXPOSE 8080
CMD ["sh", "-c", "uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-8080}"]
