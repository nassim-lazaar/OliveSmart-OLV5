import json
import sys
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import MagicMock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import worker
from config import EXCHANGE, RK_FORECAST_COMPLETED


def _sample_result():
    return {
        "estimateKgHa": 1820.5,
        "lowerKgHa": 1500.0,
        "upperKgHa": 2140.0,
        "confidence": 0.90,
        "explanations": [{"featureName": "ndvi_mean", "shapValue": 140.0}],
        "metrics": {"cqr_margin_kg_ha": 95.0},
        "modelVersion": "xgboost-v2",
        "datasetVersion": "olv5-test",
        "durationMs": 25,
    }


def test_upload_to_minio_skipped_when_disabled(monkeypatch):
    monkeypatch.setenv("MINIO_ENABLED", "false")
    fake_boto = MagicMock()
    monkeypatch.setattr(worker, "boto3", fake_boto)

    uri = worker._upload_to_minio("job-123", {"ok": True})
    assert uri == f"s3://{worker.FORECAST_BUCKET}/job-123.json"
    fake_boto.client.assert_not_called()


def test_upload_to_minio_enabled_and_error_handled(monkeypatch):
    monkeypatch.setenv("MINIO_ENABLED", "true")
    fake_boto = MagicMock()
    fake_s3 = MagicMock()
    fake_boto.client.return_value = fake_s3
    monkeypatch.setattr(worker, "boto3", fake_boto)

    uri = worker._upload_to_minio("job-456", {"hello": "world"})
    assert uri == f"s3://{worker.FORECAST_BUCKET}/job-456.json"
    fake_s3.put_object.assert_called_once()

    fake_s3.put_object.side_effect = RuntimeError("minio offline")
    uri_err = worker._upload_to_minio("job-789", {"hello": "world"})
    assert uri_err == f"s3://{worker.FORECAST_BUCKET}/job-789.json"


def test_handle_message_success_acks_and_records_metric(monkeypatch):
    monkeypatch.setenv("MINIO_ENABLED", "false")
    engine = MagicMock()
    engine.predict.return_value = _sample_result()
    metric_cb = MagicMock()
    channel = MagicMock()
    method = SimpleNamespace(delivery_tag=42)

    w = worker.ForecastRabbitWorker(engine=engine, on_inference_metric=metric_cb)
    payload = {
        "jobId": "job-1",
        "requestId": "req-1",
        "parcelId": "parcel-1",
        "campaign": 2025,
        "features": {"ndvi_mean": 0.55},
        "modelVersion": "xgboost-v2",
        "requestedBy": "user@example.com",
        "traceId": "trace-1",
    }
    w._handle_message(channel, method, json.dumps(payload).encode("utf-8"))

    engine.predict.assert_called_once_with({"ndvi_mean": 0.55}, "xgboost-v2")
    channel.basic_publish.assert_called_once()
    pub_kwargs = channel.basic_publish.call_args.kwargs
    assert pub_kwargs["exchange"] == EXCHANGE
    assert pub_kwargs["routing_key"] == RK_FORECAST_COMPLETED
    event = json.loads(pub_kwargs["body"].decode("utf-8"))
    assert event["status"] == "COMPLETED"
    assert event["jobId"] == "job-1"
    assert event["estimateKgHa"] == 1820.5

    channel.basic_ack.assert_called_once_with(delivery_tag=42)
    channel.basic_nack.assert_not_called()
    metric_cb.assert_called_once_with("success", 0.025)


def test_handle_message_invalid_json_nacks_without_publish(monkeypatch):
    monkeypatch.setenv("MINIO_ENABLED", "false")
    engine = MagicMock()
    metric_cb = MagicMock()
    channel = MagicMock()
    method = SimpleNamespace(delivery_tag=7)

    w = worker.ForecastRabbitWorker(engine=engine, on_inference_metric=metric_cb)
    w._handle_message(channel, method, b"{invalid-json")

    channel.basic_publish.assert_not_called()
    channel.basic_ack.assert_not_called()
    channel.basic_nack.assert_called_once_with(delivery_tag=7, requeue=False)
    metric_cb.assert_called_once_with("error", 0.0)


def test_handle_message_predict_error_publishes_failed_and_nacks(monkeypatch):
    monkeypatch.setenv("MINIO_ENABLED", "false")
    engine = MagicMock()
    engine.predict.side_effect = RuntimeError("model failure")
    metric_cb = MagicMock()
    channel = MagicMock()
    method = SimpleNamespace(delivery_tag=99)

    w = worker.ForecastRabbitWorker(engine=engine, on_inference_metric=metric_cb)
    payload = {
        "jobId": "job-err",
        "requestId": "req-err",
        "parcelId": "parcel-2",
        "campaign": 2025,
        "features": {},
    }
    w._handle_message(channel, method, json.dumps(payload).encode("utf-8"))

    channel.basic_publish.assert_called_once()
    event = json.loads(channel.basic_publish.call_args.kwargs["body"].decode("utf-8"))
    assert event["status"] == "FAILED"
    assert event["jobId"] == "job-err"
    assert "model failure" in event["errorCode"]

    channel.basic_ack.assert_not_called()
    channel.basic_nack.assert_called_once_with(delivery_tag=99, requeue=False)
    metric_cb.assert_called_once_with("error", 0.0)


def test_worker_stop_sets_event():
    w = worker.ForecastRabbitWorker(engine=MagicMock())
    assert not w._stop_event.is_set()
    w.stop()
    assert w._stop_event.is_set()
