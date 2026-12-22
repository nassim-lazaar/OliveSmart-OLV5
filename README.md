# OliveSmart (OLV-5) — Event-Driven Microservices Platform for Conformal Olive Yield Forecasting

[![Open In Colab](https://colab.research.google.com/assets/colab-badge.svg)](https://colab.research.google.com/github/nassim-lazaar/OliveSmart-OLV5/blob/main/notebooks/OliveSmart_OLV5_ColabPro_Manipulations.ipynb)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](Licence.txt)
[![Java 21](https://img.shields.io/badge/Java-21%20%7C%20Spring%20Boot%203.4-6DB33F.svg)](https://spring.io/projects/spring-boot)
[![Angular 19](https://img.shields.io/badge/Angular-19%20%7C%20Signals-DD0031.svg)](https://angular.dev)
[![FastAPI](https://img.shields.io/badge/Python-3.11%20%7C%20FastAPI%20%7C%20PyTorch-009688.svg)](https://fastapi.tiangolo.com)

**EMSI Marrakech — 5e année Ingénierie Informatique et Réseaux (IIR / 2DSI), Sujet 2.3 [OLV-5] (2026–2027)**  
**Team:** Nassim Lazaar · Rania Et-Thami · Jad Charif Chakiri  
**Supervisors:** Pr. Mohamed Lachgar (Microservices & SoftwareX) · Pr. Oumayma Ouedrhiri (Deep Learning & Methodology)

OliveSmart (OLV-5) is a reproducible, containerized polyglot microservices platform for pre-harvest olive yield forecasting and operational harvest planning in Morocco. It decouples **Java 21 / Spring Boot 3.4** orchestration (Database-per-Service on PostgreSQL/PostGIS, Keycloak OAuth2/OIDC, RabbitMQ event choreography, Redis rate limiting) from an isolated **Python FastAPI** ML/DL inference worker (`Ridge`, `Random Forest`, `XGBoost`, `CatBoost`, `PyTorch ResMLP`, `CQR` 90% conformal intervals, `SHAP` explanations, `MLflow`), paired with an **Angular 19** + Leaflet GIS web dashboard served via Nginx.

---

## Architecture Overview

![OliveSmart (OLV-5) Distributed Microservices Reference Architecture](docs/diagrams/fig1_architecture.png)

### Core End-to-End Workflow (BPMN 2.0)

![OliveSmart (OLV-5) BPMN 2.0 Core Process Orchestration](docs/diagrams/fig2_workflow.png)

---

## Services & Ports

| Service | Stack | Host Port | Database / Store | Responsibility |
|---|---|---:|---|---|
| **frontend** | Angular 19 (Signals, Leaflet) + Nginx | `3000` | — | Interactive PostGIS map, harvests, async AI forecasts + SHAP, scenarios, ML Lab, alerts |
| **api-gateway** | Spring Cloud Gateway (WebFlux) | `8080` | Redis (`6379`) | JWT validation, RBAC (`POST /api/ml/train` restricted), rate limiting, routing |
| **keycloak** | Keycloak 26.0 (OAuth2 / OIDC) | `8180` | `keycloak_db` | Realm `OliveSmart`, roles & `parcel_ids` scoped JWT claims |
| **eureka-server** | Spring Cloud Netflix Eureka | `8761` | — | Dynamic service registry & discovery |
| **config-server** | Spring Cloud Config | `8888` | `config-repo/` | Centralized YAML configuration |
| **farm-service** | Spring Boot 3.4 + PostGIS | `8081` | `farm_db` (EPSG:4326) | Farms, parcels, GeoJSON polygons, tree density & ownership checks |
| **harvest-record-service** | Spring Boot 3.4 | `8082` | `harvest_db` | Harvest declarations, plausibility checks, agronomic validation |
| **yield-feature-service** | Spring Boot 3.4 | `8083` | `feature_db` | Strict anti-leakage (`< forecast_date`) feature assembly |
| **yield-forecast-service** | Spring Boot 3.4 | `8084` | `forecast_db` | Async `202 Accepted` orchestration, CQR interval & SHAP storage |
| **harvest-planning-service** | Spring Boot 3.4 | `8085` | `planning_db` | `PRUDENT / MEDIAN / OPTIMISTIC` plans, labor/logistics & `>15%` gap detection |
| **notification-service** | Spring Boot 3.4 + MailHog | `8086` | `notif_db` | Idempotent alerts (`FORECAST_READY`, `PLAN_GAP`, `MISSING_DATA`) + SMTP |
| **yield-ml-worker** | Python 3.11 + FastAPI + RabbitMQ | `127.0.0.1:8090` | MinIO + MLflow | Model inference, conformal prediction, SHAP, training API |
| **rabbitmq** | RabbitMQ 3.13 Management | `5672` / `15672` | `rabbitmq_data` | Topic exchange `olive.events` + DLX/DLQ `olive.dlq` |
| **minio** | MinIO S3-compatible | `9000` / `9001` | `minio_data` | Model artifacts, datasets & forecast outputs |
| **mlflow** | MLflow 2.19 | `5000` | `mlflow_db` + S3 | Experiment tracking & model registry |
| **prometheus** / **grafana** / **zipkin** | Observability stack | `9090` / `3001` / `9411` | `grafana_data` | Metrics, dashboards & distributed OpenTelemetry tracing |
| **mailhog** | Local SMTP sink | `1025` / `8025` | — | Local email notification inspection |

---

## Quickstart (Reproducible Docker Compose)

> **Prerequisites:** Docker Engine >= 24, Docker Compose v2, >= 16 GB RAM recommended for full 23-container stack (memory-frugal JVM flags `-Xmx180m` & staged startup work smoothly on 8 GB hosts).

```bash
git clone https://github.com/nassim-lazaar/OliveSmart-OLV5.git
cd OliveSmart-OLV5
cp .env.example .env
docker compose up --build -d
```

For low-RAM laptops (8 GB RAM), start in waves with `COMPOSE_PARALLEL_LIMIT=2`:

```powershell
$env:COMPOSE_PARALLEL_LIMIT = "2"
docker compose up -d postgres-farm postgres-services redis rabbitmq minio minio-init mailhog keycloak
docker compose up --build -d config-server eureka-server
docker compose up --build -d farm-service harvest-record-service yield-feature-service yield-forecast-service harvest-planning-service notification-service yield-ml-worker api-gateway frontend
```

### End-to-End Verification (`P1`, `P2`, `P3`)

```powershell
.\scripts\e2e_demo.ps1
```

### Demo Keycloak Accounts (`http://localhost:3000`)

| Username | Password | Role | Access Scope |
|---|---|---|---|
| `farmer1` | `farmer123` | `FARMER` | Scoped to own parcels (`parcel_ids` JWT claim) |
| `agronomist1` | `agro123` | `AGRONOMIST` | Harvest validation, forecasts, scenarios |
| `datascientist1` | `ds123` | `DATA_SCIENTIST` | ML experiments lab & `POST /api/ml/train` |
| `admin1` | `admin123` | `ADMIN` | Full platform access |

---

## Deep Learning & Moroccan Dataset Manipulations (`M1–M8`)

> **Scientific Transparency Note:** No public, dated Moroccan *orchard-level* olive yield dataset is currently available. We strictly separate **Track A** (100% real public **FAOSTAT QCL** 45-country series + **real 6-basin Morocco NASA POWER** `1981–2025`, `std > 0` verified) from **Track B** (clearly labeled *semi-synthetic parcel disaggregation* anchored to real Morocco FAOSTAT `~1,584 kg/ha` & real 6-basin climate for pipeline/service verification).

Click the **Open in Colab** badge at the top to run the full **Google Colab Pro (A100 / L4 / T4 / TPU auto-detected)** notebook executing all **8 manipulations (`M1–M8`)** with equalized Optuna TPE (`30` trials) × `5` seeds:

- **M1:** 1-point vs **6-basin olive-area-weighted real Morocco NASA POWER** (`Fes-Meknes`, `Marrakech-Safi`, `Beni Mellal-Khenifra`, `Tanger-Tetouan-Al Hoceima`, `Oriental`, `Souss-Massa`) + flag `A` & `<500 ha` outlier sensitivity.
- **M2:** Agronomic stress features (`SPI-3/6/12`, `GDD`, heat stress, `VPD`, winter chilling proxy, `alternance × SPI-6`).
- **M3:** 5 target transforms (`y`, `y/μ5`, `log(1+y)`, residual `Δy = y − lag2`, country z-score).
- **M4:** 4 DL architectures (`Baseline MLP`, **`ResMLP`**, **`Multi-Branch Temporal-Attention BiGRU`** on real 12-month climate + 5-lag yield + country embedding, `1D-TCN`).
- **M5:** 5 loss functions (`MSE`, `MAE`, `Huber`, multi-head `Pinball/Quantile`, **`Drought-Asymmetric L1`**).
- **M6:** Optimizers (`Adam`/`AdamW`/`SGD`), schedulers (`CosineAnnealingLR`/`ReduceLROnPlateau`), regularization & equalized Optuna TPE.
- **M7:** Conformal calibration (`Split Abs`, `Split Rel`, **`True Multi-Head CQR`**, `Vol-Norm`, **`ACI`**).
- **M8:** `SHAP` + grouped permutation importance + regional/drought bias + 2,000-draw country-cluster bootstrap.

### Verified Track A Results (Real Data, Local Seed-42 Check; `Train <= 2016`, `Val 2017–2018`, `Cal 2019–2020`, `Test 2021–2024`, `n = 161`)

| Model / Manipulation | Val MAE (`2017–2018`) | Test MAE (`2021–2024`) | `R²` | Morocco `2023–2024` MAE |
|---|---:|---:|---:|---:|
| Persistence (`lag2`) | — | 635.9 | 0.805 | 677.8 |
| M1 Ridge (`6-basin`) | 863.7 | 547.4 | 0.881 | 773.4 |
| M2 Ridge (`Hist + M2 agro stress`) | 864.0 | 547.9 | 0.886 | **588.5** |
| M4 Baseline MLP (`raw`, `MSE`) | 870.1 | 601.7 | 0.863 | 580.8 |
| M4/M5 **`ResMLP`** (`M2`, `Δlag2`, `Pinball`) | **750.1** | **564.6** | 0.865 | 588.0 |
| M4/M5 **`ResMLP`** (`M2`, `Δlag2`, `Drought-Asym L1`) | 788.9 | 615.2 | 0.859 | **465.0** |
| M4/M5 **`Attn-BiGRU`** (`12m real`, `Pinball`) | **739.0** | **563.3** | **0.869** | 636.8 |
| M4/M5 **`Attn-BiGRU`** (`12m real`, `Drought-Asym L1`) | 776.0 | 621.8 | 0.856 | **408.3** (`−47%` vs M1 Ridge) |

Conformal **`True_CQR` (90% target)** achieves **89.4% PICP** globally (MPIW `2,417 kg/ha`) and **100% coverage** during Morocco's `2023–2024` drought. Detailed French notes: [`docs/Manipulations_DL_Prof_Ouedrhiri.md`](docs/Manipulations_DL_Prof_Ouedrhiri.md).

---

## Repository Structure

```text
OliveSmart-OLV5/
├── api-gateway/                  # Spring Cloud Gateway (reactive JWT + RBAC + Redis rate limit)
├── config-server/ config-repo/   # Centralized Spring Cloud Config YAML
├── eureka-server/                # Service discovery
├── common-lib/                   # Shared ParcelGuard JWT scoping & RabbitMQ event contracts
├── farm-service/                 # PostGIS parcels & ownership enforcement
├── harvest-record-service/       # Harvest declaration & plausibility validation
├── yield-feature-service/        # Anti-leakage feature engineering
├── yield-forecast-service/       # Async 202 orchestration, conformal & SHAP persistence
├── harvest-planning-service/     # Prudent / Median / Optimistic scenario engine
├── notification-service/         # Alerts & SMTP notification dispatch
├── yield-ml-worker/              # FastAPI + RabbitMQ worker (real FAOSTAT/NASA POWER data)
├── frontend/                     # Angular 19 + Signals + Leaflet SPA (served via Nginx)
├── infra/                        # Postgres init, Keycloak realm, RabbitMQ, Prometheus, Grafana, MLflow
├── notebooks/                    # Google Colab Pro A100 Master Notebook (M1–M8)
├── docs/                         # Vector diagrams (fig1/fig2), French DL guide, measured metrics
├── softwarex/                    # Elsevier SoftwareX LaTeX manuscript & figures
├── scripts/e2e_demo.ps1          # Automated P1/P2/P3 end-to-end verification
├── docker-compose.yml            # Reproducible memory-tuned multi-service stack
├── Licence.txt / LICENSE         # MIT License
└── README.md
```

---

## License & Citation

Released under the **MIT License** — see [`Licence.txt`](Licence.txt).  
SoftwareX manuscript source: [`softwarex/OliveSmart_SoftwareX.tex`](softwarex/OliveSmart_SoftwareX.tex) · Ready-to-upload Overleaf bundle: [`OliveSmart_SoftwareX_Overleaf.zip`](OliveSmart_SoftwareX_Overleaf.zip).

## Live Measured Infrastructure Performance (18 Core Containers)

Measured via `api-gateway` on an `Intel Core i5-7300U` (2C/4T, `7.85 GB` host RAM, Docker WSL2 cap `3.75 GiB`) — raw data in [`docs/measured_infra_metrics.json`](docs/measured_infra_metrics.json):

- **Total active RAM (18 containers):** `2,570.85 MiB` (`2.51 GiB`; Angular Nginx frontend `4.67 MiB`).
- **Gateway latency (P50 / P95):** `GET /api/parcels/{id}` `33.37 / 73.49 ms` · `GET /api/harvests` `33.50 / 84.20 ms` · `GET /api/yield-forecasts` `39.72 / 90.72 ms` · `GET /api/ml/experiments/summary` `32.49 / 45.58 ms`.
- **Stability tuning:** `Dockerfile.spring` raises `-XX:MaxMetaspaceSize` from `112m` to `160m` after repeated sustained `POST /api/yield-forecasts` stress calls triggered a Metaspace limit in `yield-feature-service`.
