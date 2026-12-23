# OliveSmart (OLV-5) — Event-Driven Microservices Platform for Conformal Olive Yield Forecasting

[![Open In Colab](https://colab.research.google.com/assets/colab-badge.svg)](https://colab.research.google.com/github/nassim-lazaar/OliveSmart-OLV5/blob/main/notebooks/OliveSmart_OLV5_ColabPro_Manipulations.ipynb)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](Licence.txt)
[![Java 21](https://img.shields.io/badge/Java-21%20%7C%20Spring%20Boot%203.4-6DB33F.svg)](https://spring.io/projects/spring-boot)
[![Angular 19](https://img.shields.io/badge/Angular-19%20%7C%20Signals-DD0031.svg)](https://angular.dev)
[![FastAPI](https://img.shields.io/badge/Python-3.11%20%7C%20FastAPI%20%7C%20PyTorch-009688.svg)](https://fastapi.tiangolo.com)
[![SonarQube Security](https://img.shields.io/badge/SonarQube%20Cloud-Security%20A-4E9BCD.svg)](https://sonarcloud.io)

**EMSI Marrakech — 5e année Ingénierie Informatique et Réseaux (IIR / 2DSI), Sujet 2.3 [OLV-5] (2026–2027)**  
**Team:** Nassim Lazaar · Rania Et-Thami · Jad Charif Chakiri  
**Supervisors:** Pr. Mohamed Lachgar (Microservices & SoftwareX) · Pr. Oumayma Ouedrhiri (Deep Learning & Methodology)

OliveSmart (OLV-5) is a reproducible, containerized polyglot microservices platform for pre-harvest olive yield forecasting and operational harvest planning in Morocco. It decouples **Java 21 / Spring Boot 3.4** orchestration (Database-per-Service on PostgreSQL/PostGIS, Keycloak OAuth2/OIDC, RabbitMQ event choreography, Redis rate limiting) from an isolated **Python FastAPI** ML/DL inference worker (`Ridge`, `Random Forest`, `XGBoost`, `CatBoost`, `PyTorch ResMLP`, `CQR` 90% conformal intervals, `SHAP` explanations, `MLflow`), paired with an **Angular 19** + Leaflet GIS web dashboard (*Atlas Agronomic Workbench*) served via Nginx.

---

## Architecture Overview

![OliveSmart (OLV-5) Distributed Microservices Reference Architecture](docs/diagrams/fig1_architecture.png)

### Core End-to-End Workflow (BPMN 2.0)

![OliveSmart (OLV-5) BPMN 2.0 Core Process Orchestration](docs/diagrams/fig2_workflow.png)

---

## 10-Microservice Architecture & Platform Infrastructure

### Core Microservices (3 Spring Cloud + 6 Domain Services + 1 Python ML Worker)

| # | Microservice | Category | Stack | Host Port | Database / Store | Responsibility |
|---:|---|---|---|---:|---|---|
| 1 | **api-gateway** | Spring Cloud | Spring Cloud Gateway (WebFlux) | `8080` | Redis (`6379`) | OIDC JWT validation, RBAC (`POST /api/ml/train` restricted), `RequestRateLimiter` (`30 req/s`, burst `60`), routing |
| 2 | **eureka-server** | Spring Cloud | Spring Cloud Netflix Eureka | `8761` | — | Dynamic service registry & discovery |
| 3 | **config-server** | Spring Cloud | Spring Cloud Config Server | `8888` | `config-repo/` | Centralized YAML configuration (`timeout-seconds: 7`, `timeoutDuration: 10s`, `catboost-v2`) |
| 4 | **farm-service** | Domain | Spring Boot 3.4 + PostGIS | `8081` | `farm_db` (PostGIS `EPSG:4326`) | Farms, parcels, GeoJSON polygons, tree density & `parcel_ids` ownership checks |
| 5 | **harvest-record-service** | Domain | Spring Boot 3.4 | `8082` | `harvest_db` | Harvest declarations, plausibility checks, agronomic validation |
| 6 | **yield-feature-service** | Domain | Spring Boot 3.4 | `8083` | `feature_db` | Anti-leakage (`< forecast_date`) feature assembly; live NASA POWER (`3s` timeout + fallback) & deterministic S2/WaPOR agronomic proxies |
| 7 | **yield-forecast-service** | Domain | Spring Boot 3.4 | `8084` | `forecast_db` | Async `202 Accepted` orchestration, CQR 90% interval & SHAP persistence (`default-model-version: catboost-v2`) |
| 8 | **harvest-planning-service** | Domain | Spring Boot 3.4 | `8085` | `planning_db` | `PRUDENT / MEDIAN / OPTIMISTIC` scenarios, labor/logistics & `>15%` gap detection |
| 9 | **notification-service** | Domain | Spring Boot 3.4 + SMTP | `8086` | `notif_db` | Idempotent alerts (`FORECAST_READY`, `PLAN_GAP`, `MISSING_DATA`) + MailHog SMTP |
| 10 | **yield-ml-worker** | ML/DL Worker | Python 3.11 + FastAPI + PyTorch | `127.0.0.1:8090` | MinIO + MLflow | Model inference, CQR conformal intervals, SHAP explanations, training API & RabbitMQ consumer |

### Client, Data, Messaging & Observability Infrastructure

| Component | Stack | Host Port | Key Configuration |
|---|---|---:|---|
| **frontend** | Angular 19 (Signals, Leaflet) + Nginx | `3000` | Atlas Agronomic Workbench SPA (PostGIS map, harvests, async forecasts + SHAP, scenarios, Labo ML, alerts) |
| **PostgreSQL / PostGIS** | PostgreSQL 16 + PostGIS 3.4 | `5432` / `5433` | Database-per-Service isolation (`farm_db` with PostGIS `EPSG:4326`; `harvest_db`, `feature_db`, `forecast_db`, `planning_db`, `notif_db`, `keycloak_db`, `mlflow_db`) |
| **Keycloak** | Keycloak 26.0 (OAuth2 / OIDC) | `8180` | Realm `OliveSmart`, RBAC roles (`FARMER`, `AGRONOMIST`, `DATA_SCIENTIST`, `ADMIN`) & `parcel_ids` JWT claims |
| **RabbitMQ** | RabbitMQ 3.13 Management | `5672` / `15672` | Topic exchange `olive.events` with Dead-Letter Exchange `olive.dlx` & Dead-Letter Queue `olive.dlq` |
| **Redis** | Redis 7 Alpine | `6379` | Backing store for Spring Cloud Gateway `RequestRateLimiter` (`30 req/s`, burst `60`) |
| **MinIO / MLflow** | MinIO S3 + MLflow 2.19 | `9000` / `9001` / `5000` | S3-compatible artifact storage, experiment tracking & model registry |
| **Prometheus / Grafana / Zipkin** | Observability Stack | `9090` / `3001` / `9411` | Micrometer metrics, dashboards & distributed tracing |
| **MailHog** | Local SMTP Sink | `1025` / `8025` | Local email alert inspection |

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

> **Scientific Transparency & Data Integrity Note (Track A vs. Track B):** No public, dated Moroccan *orchard-level* olive yield dataset is currently available.
> - **Track A (Offline Executed M1–M8 Notebook):** Uses **100% real** public **FAOSTAT QCL** (45 countries, `1967–2024`) + **real NASA POWER** (45 countries + 6 olive-area-weighted Moroccan basins, `1981–2025`, `std > 0` verified). No Sentinel-2 or WaPOR v3 CSVs were executed inside the offline notebook.
> - **Track B (Live Operational App — `yield-feature-service` & `yield-ml-worker`):** Uses live **NASA POWER** (`3s` timeout + deterministic fallback) with deterministic agronomic **S2/WaPOR proxies** and calibrated **semi-synthetic Moroccan parcel disaggregation** for end-to-end parcel-level operational forecasting.

Click the **Open in Colab** badge at the top to reproduce [`notebooks/OliveSmart_OLV5_ColabPro_Manipulations.ipynb`](notebooks/OliveSmart_OLV5_ColabPro_Manipulations.ipynb). All executed CSVs, JSONs, and 7 publication-ready PNG figures are archived in [`docs/olv5_results/`](docs/olv5_results/).

- **M1:** 1-point vs **6-basin olive-area-weighted real Morocco NASA POWER** (`Fes-Meknes`, `Marrakech-Safi`, `Beni Mellal-Khenifra`, `Tanger-Tetouan-Al Hoceima`, `Oriental`, `Souss-Massa`) + flag `A` & `<500 ha` outlier sensitivity.
- **M2:** Causal agronomic stress features (`SPI-3/6/12`, `GDD`, heat stress, `VPD`, winter chilling proxy, `alternance × SPI-6`).
- **M3:** 5 target transforms (`y`, `y/μ5`, `log(1+y)`, residual `Δy = y − lag2`, country z-score).
- **M4:** 4 DL architectures (`Baseline MLP`, **`ResMLP`**, **`Multi-Branch Temporal-Attention BiGRU`** on real 12-month climate + 5-lag yield + country embedding, **`1D-TCN`**).
- **M5:** 5 loss functions (`MSE`, `MAE`, `Huber`, multi-head `Pinball/Quantile`, **`drought_asym_l1`**).
- **M6:** Optimizers (`Adam`/`AdamW`/`SGD`), schedulers (`CosineAnnealingLR`/`ReduceLROnPlateau`), equalized Optuna TPE (`30` trials) × `5` seeds (`42..46`) & rolling `B1–B4`.
- **M7:** Conformal calibration (`Split_Abs`, `Split_Rel`, **`True_CQR`**, `Vol_Norm`, **`ACI_VolNorm`**).
- **M8:** `SHAP` global importance + regional/drought subgroup bias + 2,000-draw country-cluster bootstrap.

### Official Executed M1–M8 Benchmark Summary (Track A — 100% Real Data, 5 Seeds, `Test 2021–2024`, `n = 161`)

| Model / Protocol | Test MAE (`kg/ha`) | RMSE (`kg/ha`) | `R²` | Morocco `2023–2024` MAE (`kg/ha`) | Source Artifact |
|---|---:|---:|---:|---:|---|
| **`Attn-BiGRU`** (5 seeds, Optuna) | **`547.0 ± 8.1`** | **`1,023.4`** | **`0.878`** | `592.2` | [`m6_5seeds_benchmark.csv`](docs/olv5_results/m6_5seeds_benchmark.csv) |
| **`1D-TCN`** (5 seeds, Optuna) | **`559.3 ± 23.2`** | `1,065.5` | `0.868` | `591.4` | [`m6_5seeds_benchmark.csv`](docs/olv5_results/m6_5seeds_benchmark.csv) |
| **`ResMLP`** (5 seeds, Optuna) | **`572.4 ± 5.5`** | `1,077.7` | `0.865` | `575.3` | [`m6_5seeds_benchmark.csv`](docs/olv5_results/m6_5seeds_benchmark.csv) |
| **`XGBoost`** (5 seeds, Optuna) | `595.6 ± 2.0` | `1,219.9` | `0.827` | `684.6` | [`m6_5seeds_benchmark.csv`](docs/olv5_results/m6_5seeds_benchmark.csv) |
| **`CatBoost`** (5 seeds, Optuna) | `644.9 ± 9.6` | `1,239.0` | `0.821` | `517.5` | [`m6_5seeds_benchmark.csv`](docs/olv5_results/m6_5seeds_benchmark.csv) |
| **M5 `drought_asym_l1`** (drought loss) | `592.6` | `1,059.1` | `0.869` | **`436.6`** | [`m5_loss_comparison.csv`](docs/olv5_results/m5_loss_comparison.csv) |

- **Statistical Significance (M8 Cluster Bootstrap, 2,000 draws):** `Attn-BiGRU` vs. `Baseline MLP` achieves `ΔMAE = −125.68 kg/ha`, 95% CI `[−232.56, −35.74]`, **`p = 0.006`** (`ResMLP` vs. `Baseline MLP`: `ΔMAE = −98.61 kg/ha`, `p = 0.013`) — see [`m8_cluster_bootstrap.json`](docs/olv5_results/m8_cluster_bootstrap.json).
- **Conformal Uncertainty Calibration (M7, 90% target):** **`True_CQR`** achieves **`88.2%` PICP** with the tightest mean interval width of **`2,167 kg/ha`** (`Split_Abs`: `88.8%` / `2,422 kg/ha`, `100%` Morocco 2023–2024 coverage) — see [`m7_conformal_calibration.csv`](docs/olv5_results/m7_conformal_calibration.csv).
- Detailed French methodology guide: [`docs/Manipulations_DL_Prof_Ouedrhiri.md`](docs/Manipulations_DL_Prof_Ouedrhiri.md).

---

## CI/CD & DevSecOps

OliveSmart (OLV-5) enforces automated quality, security, and container validation across both **GitHub Actions** and **Jenkins**:

- **GitHub Actions ([`.github/workflows/ci-devsecops.yml`](.github/workflows/ci-devsecops.yml)):**
  - `java-test-coverage`: JDK 21 `./mvnw -B verify` + JaCoCo XML coverage across all Maven modules.
  - `python-test-coverage`: Python 3.11 `ruff check .` + `pytest --ignore=tests/test_ml_pipeline.py` with XML coverage in `yield-ml-worker/`.
  - `frontend-test-build`: Node.js 24 Jest CI tests (`npm --prefix frontend run test:ci`), LCOV normalization, and Angular production build.
  - `sonarqube-analysis`: Aggregates Java JaCoCo, Python Cobertura XML, and Angular LCOV into **SonarQube Cloud** (**`Security: A`**).
  - `devsecops-sast-sca`: **Semgrep SAST** (`p/java`, `p/python`, `p/typescript`, `p/owasp-top-ten`) + **Trivy SCA** vulnerability scan & CycloneDX SBOM artifact (`sbom-olivesmart-olv5.cdx.json`).
  - `cd-docker-publish`: Multi-service matrix build & push to GHCR (`ghcr.io/nassim-lazaar/olivesmart-olv5/*`) on release tags (`v*`) or manual dispatch.
- **Declarative Jenkins Pipeline ([`Jenkinsfile`](Jenkinsfile)):**
  - Mirrors the full Maven, Python (`ruff` + `pytest`), and Angular (`test:ci` + production build) stages, archives JUnit/JaCoCo/Cobertura/LCOV reports, runs **SonarQube Cloud** with `-Dsonar.qualitygate.wait=true`, and validates `docker compose config -q`.

---

## Repository Structure

```text
OliveSmart-OLV5/
├── api-gateway/                  # Spring Cloud Gateway (reactive JWT + RBAC + Redis 30 req/s rate limit)
├── config-server/ config-repo/   # Centralized Spring Cloud Config YAML
├── eureka-server/                # Service discovery
├── common-lib/                   # Shared ParcelGuard JWT scoping & RabbitMQ event contracts
├── farm-service/                 # PostGIS parcels & ownership enforcement
├── harvest-record-service/       # Harvest declaration & plausibility validation
├── yield-feature-service/        # Anti-leakage feature engineering (live NASA POWER 3s + S2/WaPOR proxies)
├── yield-forecast-service/       # Async 202 orchestration, conformal & SHAP persistence
├── harvest-planning-service/     # Prudent / Median / Optimistic scenario engine
├── notification-service/         # Alerts & SMTP notification dispatch
├── yield-ml-worker/              # FastAPI + RabbitMQ ML/DL worker
├── frontend/                     # Angular 19 + Signals + Leaflet SPA (served via Nginx)
├── infra/                        # Postgres init, Keycloak realm, RabbitMQ, Prometheus, Grafana, MLflow
├── notebooks/                    # Executed Google Colab Pro Master Notebook (M1–M8)
├── docs/
│   ├── olv5_results/             # Official M1–M8 CSVs, JSONs, 7 PNG figures & real data cache
│   └── diagrams/                 # Vector architecture & BPMN diagrams (fig1/fig2)
├── softwarex/                    # Elsevier SoftwareX LaTeX manuscript & figures
├── .github/workflows/            # GitHub Actions CI/CD & DevSecOps (ci-devsecops.yml)
├── Jenkinsfile                   # Declarative Jenkins pipeline with SonarQube Quality Gate wait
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
