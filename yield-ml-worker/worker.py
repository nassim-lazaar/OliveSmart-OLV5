"""
Background RabbitMQ worker for OliveSmart [OLV-5]:
  - Consumes `forecast.requested` from `q.ml.forecast.requested`
  - Executes YieldInferenceEngine (estimate + conformal interval + SHAP)
  - Uploads forecast JSON artifact to MinIO (`s3://olivesmart-forecasts/{jobId}.json`)
  - Publishes `forecast.completed` to `olive.events` matching Java ForecastCompletedEvent
"""

from __future__ import annotations

import json
import logging
import os
import threading
from datetime import UTC, datetime
from typing import Any

import pika

from config import (
    EXCHANGE,
    FORECAST_BUCKET,
    MINIO_ACCESS_KEY,
    MINIO_ENDPOINT,
    MINIO_SECRET_KEY,
    QUEUE_FORECAST_REQUESTED,
    RABBITMQ_HOST,
    RABBITMQ_PASS,
    RABBITMQ_PORT,
    RABBITMQ_USER,
    RK_FORECAST_COMPLETED,
    RK_FORECAST_REQUESTED,
)
from inference import YieldInferenceEngine

logger = logging.getLogger("olivesmart.worker")

try:
    import boto3
    from botocore.client import Config as BotoConfig
except ImportError:
    boto3 = None


def _upload_to_minio(job_id: str, payload: dict[str, Any]) -> str:
    uri = f"s3://{FORECAST_BUCKET}/{job_id}.json"
    minio_enabled = os.getenv("MINIO_ENABLED", "true").lower() in ("1", "true", "yes")
    if not minio_enabled or boto3 is None:
        return uri
    try:
        s3 = boto3.client(
            "s3",
            endpoint_url=MINIO_ENDPOINT,
            aws_access_key_id=MINIO_ACCESS_KEY,
            aws_secret_access_key=MINIO_SECRET_KEY,
            config=BotoConfig(
                signature_version="s3v4",
                connect_timeout=2,
                read_timeout=3,
                retries={"max_attempts": 1},
            ),
            region_name="us-east-1",
        )
        s3.put_object(
            Bucket=FORECAST_BUCKET,
            Key=f"{job_id}.json",
            Body=json.dumps(payload, indent=2).encode("utf-8"),
            ContentType="application/json",
        )
    except Exception as exc:
        logger.warning("MinIO upload skipped for %s (%s)", job_id, exc)
    return uri


class ForecastRabbitWorker(threading.Thread):
    def __init__(self, engine: YieldInferenceEngine, on_inference_metric=None) -> None:
        super().__init__(daemon=True, name="olive-ml-rabbitmq-worker")
        self.engine = engine
        self.on_inference_metric = on_inference_metric
        self._stop_event = threading.Event()
        self.connected = False

    def stop(self) -> None:
        self._stop_event.set()

    def run(self) -> None:
        while not self._stop_event.is_set():
            try:
                credentials = pika.PlainCredentials(RABBITMQ_USER, RABBITMQ_PASS)
                params = pika.ConnectionParameters(
                    host=RABBITMQ_HOST,
                    port=RABBITMQ_PORT,
                    credentials=credentials,
                    heartbeat=60,
                    blocked_connection_timeout=30,
                )
                connection = pika.BlockingConnection(params)
                channel = connection.channel()
                channel.exchange_declare(exchange=EXCHANGE, exchange_type="topic", durable=True)
                channel.queue_declare(
                    queue=QUEUE_FORECAST_REQUESTED,
                    durable=True,
                    arguments={
                        "x-dead-letter-exchange": "olive.dlx",
                        "x-dead-letter-routing-key": "dead-letter",
                    },
                )
                channel.queue_bind(
                    exchange=EXCHANGE,
                    queue=QUEUE_FORECAST_REQUESTED,
                    routing_key=RK_FORECAST_REQUESTED,
                )
                channel.basic_qos(prefetch_count=1)
                self.connected = True
                logger.info("Connected to RabbitMQ %s:%d, listening on %s",
                            RABBITMQ_HOST, RABBITMQ_PORT, QUEUE_FORECAST_REQUESTED)

                for method, _properties, body in channel.consume(QUEUE_FORECAST_REQUESTED, inactivity_timeout=1.0):
                    if self._stop_event.is_set():
                        break
                    if method is None:
                        continue
                    self._handle_message(channel, method, body)

                connection.close()
            except Exception as exc:
                self.connected = False
                logger.warning("RabbitMQ connection error (%s); retrying in 5s...", exc)
                self._stop_event.wait(5.0)

    def _handle_message(self, channel, method, body: bytes) -> None:
        job_id = "unknown"
        req: dict[str, Any] = {}
        try:
            req = json.loads(body.decode("utf-8"))
            job_id = req.get("jobId", "unknown")
            features = req.get("features") or {}
            result = self.engine.predict(features, req.get("modelVersion"))

            artifact_uri = _upload_to_minio(job_id, {
                "jobId": job_id,
                "requestId": req.get("requestId"),
                "parcelId": req.get("parcelId"),
                "campaign": req.get("campaign"),
                "result": result,
            })

            completed_event = {
                "jobId": job_id,
                "status": "COMPLETED",
                "requestId": req.get("requestId"),
                "parcelId": req.get("parcelId"),
                "campaign": req.get("campaign"),
                "areaHa": req.get("areaHa") if req.get("areaHa") is not None else features.get("area_ha"),
                "region": req.get("region"),
                "resultUri": artifact_uri,
                "estimateKgHa": result["estimateKgHa"],
                "lowerKgHa": result["lowerKgHa"],
                "upperKgHa": result["upperKgHa"],
                "confidence": result["confidence"],
                "explanations": result["explanations"],
                "metrics": result["metrics"],
                "modelVersion": result["modelVersion"],
                "datasetVersion": req.get("datasetVersion") or result["datasetVersion"],
                "durationMs": result["durationMs"],
                "errorCode": None,
                "requestedBy": req.get("requestedBy"),
                "traceId": req.get("traceId"),
                "createdAt": datetime.now(UTC).isoformat(),
            }

            channel.basic_publish(
                exchange=EXCHANGE,
                routing_key=RK_FORECAST_COMPLETED,
                body=json.dumps(completed_event).encode("utf-8"),
                properties=pika.BasicProperties(content_type="application/json", delivery_mode=2),
            )
            channel.basic_ack(delivery_tag=method.delivery_tag)
            if self.on_inference_metric:
                self.on_inference_metric("success", result["durationMs"] / 1000.0)
            logger.info("Completed forecast jobId=%s -> %.1f kg/ha [%.1f - %.1f]",
                        job_id, result["estimateKgHa"], result["lowerKgHa"], result["upperKgHa"])
        except Exception as exc:
            logger.exception("Failed forecast jobId=%s", job_id)
            if req.get("requestId"):
                failed_event = {
                    "jobId": job_id,
                    "status": "FAILED",
                    "requestId": req.get("requestId"),
                    "parcelId": req.get("parcelId"),
                    "campaign": req.get("campaign", 0),
                    "resultUri": None,
                    "estimateKgHa": None,
                    "lowerKgHa": None,
                    "upperKgHa": None,
                    "confidence": None,
                    "explanations": [],
                    "metrics": {},
                    "modelVersion": req.get("modelVersion", "unknown"),
                    "datasetVersion": req.get("datasetVersion", "unknown"),
                    "durationMs": 0,
                    "errorCode": str(exc)[:75],
                    "requestedBy": req.get("requestedBy"),
                    "traceId": req.get("traceId"),
                    "createdAt": datetime.now(UTC).isoformat(),
                }
                channel.basic_publish(
                    exchange=EXCHANGE,
                    routing_key=RK_FORECAST_COMPLETED,
                    body=json.dumps(failed_event).encode("utf-8"),
                    properties=pika.BasicProperties(content_type="application/json", delivery_mode=2),
                )
            channel.basic_nack(delivery_tag=method.delivery_tag, requeue=False)
            if self.on_inference_metric:
                self.on_inference_metric("error", 0.0)
