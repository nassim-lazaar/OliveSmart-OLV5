# syntax=docker/dockerfile:1.7
FROM python:3.11-slim

WORKDIR /app

RUN apt-get update && apt-get install -y --no-install-recommends \
    build-essential \
    libgomp1 \
    curl \
    && rm -rf /var/lib/apt/lists/*

RUN groupadd --system appuser && useradd --system --gid appuser --home-dir /app --create-home appuser

COPY yield-ml-worker/requirements.txt .
RUN pip install --no-cache-dir --default-timeout=180 --retries=10 --index-url https://download.pytorch.org/whl/cpu torch==2.5.1+cpu \
    && grep -v '^torch==' requirements.txt > /tmp/req_notorch.txt \
    && pip install --no-cache-dir --default-timeout=180 --retries=10 -r /tmp/req_notorch.txt \
    && rm -f /tmp/req_notorch.txt

COPY --chown=appuser:appuser yield-ml-worker/ ./

RUN mkdir -p /app/artifacts /app/data/raw /app/data/processed \
    && chown -R appuser:appuser /app

USER appuser

EXPOSE 8090

HEALTHCHECK --interval=20s --timeout=5s --retries=5 --start-period=30s \
  CMD curl -fsS http://localhost:8090/health || exit 1

CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8090"]
