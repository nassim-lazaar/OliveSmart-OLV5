# OliveSmart (OLV-5)

*Event-Driven Microservices Platform for Conformal Olive Yield Forecasting & Harvest Planning*

[![Open In Colab](https://img.shields.io/badge/Open_in_Colab-F9AB00?style=for-the-badge&logo=googlecolab&logoColor=white)](https://colab.research.google.com/github/nassim-lazaar/OliveSmart-OLV5/blob/main/notebooks/OliveSmart_OLV5_ColabPro_Manipulations.ipynb)
[![SonarQube Quality Gate](https://img.shields.io/badge/Quality_Gate-Passed-4E9BCD?style=for-the-badge&logo=sonarqubecloud&logoColor=white)](https://sonarcloud.io/project/overview?id=nassim-lazaar_OliveSmart-OLV5)
[![Security Rating](https://img.shields.io/badge/Security_Rating-A-2ECC71?style=for-the-badge&logo=sonarqubecloud&logoColor=white)](https://sonarcloud.io/project/overview?id=nassim-lazaar_OliveSmart-OLV5)
[![License: MIT](https://img.shields.io/badge/License-MIT-green?style=for-the-badge)](Licence.txt)

---

## Overview

**OliveSmart (OLV-5)** is an open-source, containerized polyglot microservices platform for pre-harvest olive yield forecasting, conformal uncertainty quantification, and operational harvest planning in Morocco.

Developed at **EMSI Marrakech** (5e année IIR / 2DSI, Sujet 2.3), it decouples six **Java 21 / Spring Boot 3.4** domain microservices (PostgreSQL/PostGIS, Keycloak OAuth2/OIDC parcel-scoped RBAC, RabbitMQ event choreography, Redis rate limiting) from an isolated **Python 3.11 / FastAPI** ML & Deep Learning worker (`CatBoost`, `XGBoost`, `PyTorch ResMLP`, `CQR`, `SHAP`, `MLflow`), paired with an **Angular 19 + Leaflet** web interface.

---

## Table of Contents

- [Why OliveSmart?](#why-olivesmart)
- [Built With](#built-with)
- [Software Architecture](#software-architecture)
- [Swagger & API Documentation](#swagger--api-documentation)
- [Getting Started](#getting-started)
  - [Prerequisites](#prerequisites)
  - [Installation](#installation)
  - [Running with Docker Compose](#running-with-docker-compose)
  - [Access Points & Demo Accounts](#access-points--demo-accounts)
- [CI/CD, DevSecOps & Code Quality](#cicd-devsecops--code-quality)
- [Scientific Evaluation & Track Summary](#scientific-evaluation--track-summary)
- [License](#license)

---

## Why OliveSmart?

### Real Earth Observation & Provenance Tracking
Ingests live zero-key **NASA POWER** climate series, **Sentinel-2 L2A** optical indices (`NDVI`/`NDMI` via Element84 STAC + windowed `rasterio` COG with SCL cloud masking), and **FAO WaPOR v3** dekadal evapotranspiration (`L2-AETI-D`), tagging every feature with explicit `LIVE` / `FALLBACK` / `PROXY` provenance badges in the UI.

### Leak-Free Conformal Forecasting & Explainability
Enforces strict pre-harvest temporal cutoffs (`< forecast_date`), produces calibrated 90% **Conformalized Quantile Regression (CQR)** intervals under drought regime shift, and renders per-parcel **SHAP** drivers directly in the dashboard.

### Automated Harvest Planning & Gap Alerts
Propagates real parcel area and region across RabbitMQ (`olive.events`) to generate **Prudent / Median / Optimistic** logistics scenarios and trigger automated `PLAN_GAP` alerts whenever validated harvests deviate by more than `15%`.

### Polyglot Isolation & Parcel-Scoped Security
Zero ML training runs inside the JVM. **Spring Cloud Gateway** enforces Keycloak OIDC JWT validation, role-based access control (`POST /api/ml/train` restricted to `DATA_SCIENTIST`/`ADMIN`), Redis rate limiting, and per-parcel JWT `parcel_ids` isolation.

---

## Built With

![Java 21](https://img.shields.io/badge/Java_21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot_3.4-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)
![Angular](https://img.shields.io/badge/Angular_19-DD0031?style=for-the-badge&logo=angular&logoColor=white)
![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=for-the-badge&logo=typescript&logoColor=white)
![Python](https://img.shields.io/badge/Python_3.11-3776AB?style=for-the-badge&logo=python&logoColor=white)
![FastAPI](https://img.shields.io/badge/FastAPI-009688?style=for-the-badge&logo=fastapi&logoColor=white)
![PyTorch](https://img.shields.io/badge/PyTorch-EE4C2C?style=for-the-badge&logo=pytorch&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL_PostGIS-4169E1?style=for-the-badge&logo=postgresql&logoColor=white)
![RabbitMQ](https://img.shields.io/badge/RabbitMQ_3.13-FF6600?style=for-the-badge&logo=rabbitmq&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-DC382D?style=for-the-badge&logo=redis&logoColor=white)
![Keycloak](https://img.shields.io/badge/Keycloak_26-4D4D4D?style=for-the-badge&logo=keycloak&logoColor=white)
![MLflow](https://img.shields.io/badge/MLflow-0194E2?style=for-the-badge&logo=mlflow&logoColor=white)
![Docker](https://img.shields.io/badge/Docker_Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white)
![Prometheus](https://img.shields.io/badge/Prometheus-E6522C?style=for-the-badge&logo=prometheus&logoColor=white)
![Grafana](https://img.shields.io/badge/Grafana-F46800?style=for-the-badge&logo=grafana&logoColor=white)

---

## Software Architecture

![OliveSmart (OLV-5) Distributed Microservices Reference Architecture](docs/diagrams/fig1_architecture.png)

### End-to-End Business Process (BPMN 2.0)

![OliveSmart (OLV-5) BPMN 2.0 Core Process Orchestration](docs/diagrams/fig2_workflow.png)

### Microservices & Ports

| Service | Stack | Port | Store | Primary Responsibility |
|---|---|---:|---|---|
| `frontend` | Angular 19 + Nginx | `3000` | — | PostGIS map, harvests, async forecasts, SHAP, ML Lab, provenance badges |
| `api-gateway` | Spring Cloud Gateway | `8080` | Redis (`6379`) | Reactive JWT validation, RBAC, CORS, token-bucket rate limiting |
| `keycloak` | Keycloak 26.0 | `8180` | `keycloak_db` | OAuth2/OIDC realm `OliveSmart`, roles & `parcel_ids` claims |
| `config-server` / `eureka-server` | Spring Cloud | `8888` / `8761` | `config-repo/` | Centralized YAML config & dynamic service discovery |
| `farm-service` | Spring Boot + PostGIS | `8081` | `farm_db` | Farms, GeoJSON parcels (`EPSG:4326`), ownership checks |
| `harvest-record-service` | Spring Boot 3.4 | `8082` | `harvest_db` | Harvest declarations, plausibility checks & agronomic validation |
| `yield-feature-service` | Spring Boot 3.4 | `8083` | `feature_db` | Anti-leakage (`< forecast_date`) assembly, DB cache & `DataProvenance` |
| `yield-forecast-service` | Spring Boot 3.4 | `8084` | `forecast_db` | Non-blocking `202 Accepted` jobs, CQR bounds & SHAP persistence |
| `harvest-planning-service` | Spring Boot 3.4 | `8085` | `planning_db` | `PRUDENT / MEDIAN / OPTIMISTIC` scenarios & `>15%` gap detection |
| `notification-service` | Spring Boot + SMTP | `8086` | `notif_db` | Idempotent alerts (`FORECAST_READY`, `PLAN_GAP`) + MailHog email |
| `yield-ml-worker` | Python 3.11 + FastAPI | `127.0.0.1:8090` | MinIO / MLflow | Inference (`catboost-v2`), CQR, SHAP, Sentinel-2/WaPOR COG & training |
| `rabbitmq` | RabbitMQ 3.13 | `5672` / `15672` | Volume | Topic exchange `olive.events` + dead-letter queue `olive.dlq` |
| `minio` / `mlflow` | S3 + Registry | `9000` / `5000` | Volumes | Artifact storage & experiment tracking |
| `prometheus` / `grafana` / `zipkin` | Observability | `9090` / `3001` / `9411` | Volumes | Metrics scraping, dashboards & OpenTelemetry distributed tracing |

---

## Swagger & API Documentation

All external HTTP calls enter through **API Gateway (`http://localhost:8080`)** with a Keycloak Bearer JWT. The Python ML worker and all six Spring Boot domain services (`springdoc-openapi-starter-webmvc-ui:2.8.5`) expose interactive **OpenAPI / Swagger UI**:

- **ML Worker Swagger UI:** `http://localhost:8090/docs`
- **ML Worker ReDoc / OpenAPI Spec:** `http://localhost:8090/redoc` · `http://localhost:8090/openapi.json`
- **Domain Services Swagger UI:** `http://localhost:<port>/swagger-ui.html` (`8081` `farm-service`, `8082` `harvest-record-service`, `8083` `yield-feature-service`, `8084` `yield-forecast-service`, `8085` `harvest-planning-service`, `8086` `notification-service`)
- **API Gateway Base URL:** `http://localhost:8080/api`

### Core REST Endpoints

| Method | Endpoint | Access / Role | Description |
|---|---|---|---|
| `POST` | `/api/parcels` | `FARMER`, `AGRONOMIST`, `ADMIN` | Create a PostGIS parcel polygon & tree density record |
| `GET` | `/api/parcels/{id}` | `ParcelGuard` | Fetch parcel details (enforces `parcel_ids` JWT claim) |
| `POST` | `/api/harvests` | `FARMER`, `AGRONOMIST` | Declare harvest yield with agronomic plausibility check |
| `POST` | `/api/harvests/{id}/validate` | `AGRONOMIST`, `ADMIN` | Validate actual harvest and trigger `>15%` gap reconciliation |
| `POST` | `/api/yield-forecasts` | Authenticated | Assemble leak-free features + provenance; return `202 Accepted` |
| `GET` | `/api/yield-forecasts/{id}` | `ParcelGuard` | Retrieve point forecast, 90% CQR interval, SHAP drivers & provenance |
| `GET` | `/api/plans/{campaign}` | Authenticated | Retrieve `PRUDENT`, `MEDIAN`, `OPTIMISTIC` harvest plans |
| `GET` | `/api/ml/experiments/summary` | Authenticated | Live benchmark metrics, ablations & CQR calibration report |
| `POST` | `/api/ml/train` | `DATA_SCIENTIST`, `ADMIN` | Trigger asynchronous model retraining pipeline (`202 Accepted`) |
| `POST` | `http://localhost:8090/earth-obs/parcel` | Internal Worker | Live Sentinel-2 L2A (`NDVI`/`NDMI`) & FAO WaPOR v3 (`AETI`) extraction |

### Asynchronous AMQP Events (`olive.events`)

| Routing Key | Producer | Consumer(s) | Payload Highlights |
|---|---|---|---|
| `yield.forecast.requested` | `yield-forecast-service` | `yield-ml-worker` | `forecastId`, `parcelId`, `areaHa`, `region`, feature vector, provenance |
| `yield.forecast.completed` | `yield-ml-worker` | `yield-forecast-service`, `harvest-planning-service`, `notification-service` | `estimateKgHa`, `lowerKgHa`, `upperKgHa`, `explanations`, `areaHa`, `region` |
| `harvest.recorded.validated` | `harvest-record-service` | `harvest-planning-service` | Validated `actualYieldKgHa` for `>15%` `PLAN_GAP` evaluation |

---

## Getting Started

### Prerequisites

- **Docker Engine** `>= 24` and **Docker Compose v2**
- **Git**
- **RAM:** `16 GB` recommended for the full 23-container observability stack (`8 GB` hosts are supported via staged startup; core 18 containers measured at **2.51 GiB RAM**)
- *(Optional for local dev)* **JDK 21**, **Node.js 20+**, **Python 3.11**

### Installation

1. **Clone the repository**
   ```bash
   git clone https://github.com/nassim-lazaar/OliveSmart-OLV5.git
   cd OliveSmart-OLV5
   ```

2. **Configure environment variables**
   ```bash
   cp .env.example .env
   ```

### Running with Docker Compose

```bash
# Build and start the stack
docker compose up --build -d

# Follow service logs
docker compose logs -f api-gateway yield-forecast-service yield-ml-worker
```

On 8 GB hosts, use staged startup with `COMPOSE_PARALLEL_LIMIT=2` (core 18 containers measured at **2.51 GiB RAM**).

### Access Points & Demo Accounts

| Service | URL |
|---|---|
| Angular 19 Dashboard | `http://localhost:3000` |
| API Gateway | `http://localhost:8080/api` |
| Keycloak Admin / OIDC | `http://localhost:8180` (realm `OliveSmart`) |
| RabbitMQ Management | `http://localhost:15672` |
| MLflow Registry | `http://localhost:5000` |
| Prometheus / Grafana / Zipkin | `http://localhost:9090` · `http://localhost:3001` · `http://localhost:9411` |
| ML Worker Swagger UI | `http://localhost:8090/docs` |

Seeded demo roles: `admin`, `data_scientist`, `agronomist1`, `farmer1` (parcel-scoped `parcel_ids` claims). Run the end-to-end verifier after startup:

```powershell
.\scripts\e2e_demo.ps1
```

---

## CI/CD, DevSecOps & Code Quality

Automated pipelines in [`.github/workflows/ci-devsecops.yml`](.github/workflows/ci-devsecops.yml) (triggered on `push`/`pull_request` to `main`/`develop`, `v*` tags, and `workflow_dispatch`) and [`Jenkinsfile`](Jenkinsfile) run:

- **Java Backend:** Maven `./mvnw -B verify` with **JaCoCo** XML coverage reports
- **Python ML Worker:** `ruff check .` and `pytest` with coverage (`yield-ml-worker/coverage.xml`)
- **Angular 19 Frontend:** `npm run test:ci` (**Jest** + LCOV coverage) and production build
- **DevSecOps SAST/SCA:** **Semgrep** (`p/java`, `p/python`, `p/typescript`, `p/owasp-top-ten`) and **Trivy** vulnerability scan + CycloneDX SBOM (`sbom-olivesmart-olv5.cdx.json`)
- **Quality Gate:** **SonarQube Cloud** analysis + GHCR Docker image publishing on tags / manual dispatch

| Metric | Verified Value |
|---|---|
| SonarQube Quality Gate | **Passed** (`9.5k` LOC) |
| Coverage | **70.4% Overall** · **84.48% New Code** (`>= 80%` required) |
| Duplications | **0.7% Overall** · **0.0% New Code** |
| Security Review Rating | **A** (`0` Security Hotspots) |
| Verified Test Suites | Maven `11/11` · Pytest `47/47` · Angular Jest `10/10` (`46/46` tests, `79.23%` statements) |

---

## Scientific Evaluation & Track Summary

- **Track A (Real Data — FAOSTAT + 6-basin NASA POWER):** 8 manipulations (M1–M8) reducing Morocco 2023–2024 drought MAE by 47% vs. Ridge (`Attn-BiGRU` Drought-Asymmetric L1: `408.3 kg/ha`) with 100% local drought coverage via 90% `True_CQR`.
- **Track B (Live Worker Pipeline — `catboost-v2`):** Semi-synthetic parcel disaggregation (`n=2,430` rows) calibrated for drought regime shift (`bias_shift` `+240.6 kg/ha`, CQR margin `±209.83 kg/ha`): Test MAE **`272.22 kg/ha`**, RMSE **`378.31`**, R² **`0.8729`**, coverage **`94.44%`**, Oriental MAE **`269.61 kg/ha`**.

![Track A drought regime and CQR evaluation](softwarex/figures/fig3_ml_drought_conformal.png)

---

## License

Released under the **MIT License** — see [`Licence.txt`](Licence.txt).