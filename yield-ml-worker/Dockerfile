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
RUN pip install --no-cache-dir --only-binary :all: --default-timeout=180 --retries=10 --index-url https://download.pytorch.org/whl/cpu torch==2.5.1+cpu \
    && pip install --no-cache-dir --only-binary :all: --default-timeout=180 --retries=10 \
      fastapi==0.115.6 \
      "uvicorn[standard]==0.32.1" \
      pydantic==2.10.3 \
      numpy==1.26.4 \
      pandas==2.2.3 \
      scikit-learn==1.5.2 \
      xgboost==2.1.3 \
      catboost==1.2.7 \
      optuna==4.1.0 \
      shap==0.46.0 \
      joblib==1.4.2 \
      requests==2.32.3 \
      rasterio==1.4.3 \
      pika==1.3.2 \
      mlflow==2.19.0 \
      boto3==1.35.90 \
      prometheus-client==0.21.1 \
      psutil==6.1.0

COPY --chown=appuser:appuser yield-ml-worker/ ./

RUN mkdir -p /app/artifacts /app/data/raw /app/data/processed \
    && chown -R appuser:appuser /app

USER appuser

EXPOSE 8090

HEALTHCHECK --interval=20s --timeout=5s --retries=5 --start-period=30s \
  CMD curl -fsS http://localhost:8090/health || exit 1

CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8090"]
