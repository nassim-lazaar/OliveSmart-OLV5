# OliveSmart (OLV-5)

*Event-Driven Microservices Platform for Conformal Olive Yield Forecasting & Harvest Planning*

[![Open In Colab](https://img.shields.io/badge/Open_in_Colab-F9AB00?style=for-the-badge&logo=googlecolab&logoColor=white)](https://colab.research.google.com/github/nassim-lazaar/OliveSmart-OLV5/blob/main/notebooks/OliveSmart_OLV5_ColabPro_Manipulations.ipynb)
[![SonarQube Quality Gate](https://img.shields.io/badge/Quality_Gate-Passed-4E9BCD?style=for-the-badge&logo=sonarqubecloud&logoColor=white)](https://sonarcloud.io/project/overview?id=nassim-lazaar_OliveSmart-OLV5)
[![Security Rating](https://img.shields.io/badge/Security_Rating-A-2ECC71?style=for-the-badge&logo=sonarqubecloud&logoColor=white)](https://sonarcloud.io/project/overview?id=nassim-lazaar_OliveSmart-OLV5)
[![License: MIT](https://img.shields.io/badge/License-MIT-green?style=for-the-badge)](./LICENSE)

---

## Overview

**OliveSmart (OLV-5)** is an open-source, containerized microservices platform for pre-harvest olive yield forecasting, conformal uncertainty quantification, and harvest planning. It decouples six **Java 21 / Spring Boot 3.4** domain services from an isolated **Python 3.11 / FastAPI** ML worker, fronted by an **Angular 19 + Leaflet** geospatial dashboard.

### Why OliveSmart?

- **Real Earth Observation & Provenance:** Ingests live **NASA POWER** climate data, **Sentinel-2 L2A** optical indices (`NDVI`/`NDMI` via Element84 STAC COG), and **FAO WaPOR v3** evapotranspiration (`L2-AETI-D`) with explicit `LIVE` / `FALLBACK` / `PROXY` badges.
- **Leak-Free Conformal Forecasting:** Enforces strict pre-harvest cutoffs (`< forecast_date`), outputs calibrated 90% **CQR** intervals under drought shift, and renders per-parcel **SHAP** explanations.
- **Automated Harvest Planning & Alerts:** Propagates parcel area and region over RabbitMQ (`olive.events`) to generate **Prudent / Median / Optimistic** scenarios and trigger `PLAN_GAP` alerts on `>15%` deviations.
- **Polyglot Isolation & Parcel-Scoped RBAC:** Zero ML runs inside the JVM. **Spring Cloud Gateway** enforces Keycloak OIDC JWT validation, role guards, Redis rate limiting, and per-parcel `parcel_ids` claims.

---

## Built With

![Angular 19](https://img.shields.io/badge/Angular_19-DD0031?style=for-the-badge&logo=angular&logoColor=white)
![Spring Boot 3.4](https://img.shields.io/badge/Spring_Boot_3.4-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)
![FastAPI](https://img.shields.io/badge/FastAPI-009688?style=for-the-badge&logo=fastapi&logoColor=white)
![PyTorch](https://img.shields.io/badge/PyTorch-EE4C2C?style=for-the-badge&logo=pytorch&logoColor=white)
![PostGIS](https://img.shields.io/badge/PostGIS-4169E1?style=for-the-badge&logo=postgresql&logoColor=white)
![RabbitMQ](https://img.shields.io/badge/RabbitMQ_3.13-FF6600?style=for-the-badge&logo=rabbitmq&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-DC382D?style=for-the-badge&logo=redis&logoColor=white)
![Keycloak](https://img.shields.io/badge/Keycloak_26-4D4D4D?style=for-the-badge&logo=keycloak&logoColor=white)
![MLflow](https://img.shields.io/badge/MLflow-0194E2?style=for-the-badge&logo=mlflow&logoColor=white)
![Docker](https://img.shields.io/badge/Docker_Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white)
![Prometheus](https://img.shields.io/badge/Prometheus-E6522C?style=for-the-badge&logo=prometheus&logoColor=white)
![Grafana](https://img.shields.io/badge/Grafana-F46800?style=for-the-badge&logo=grafana&logoColor=white)

---

## Table of Contents

- [Overview](#overview)
- [Built With](#built-with)
- [Software Architecture](#software-architecture)
- [Swagger & API Documentation](#swagger--api-documentation)
- [Platform Preview](#platform-preview)
- [Getting Started & Usage](#getting-started--usage)
- [ML Evaluation & Code Quality](#ml-evaluation--code-quality)
- [Contributing](#contributing)
- [Contributors](#contributors)
- [Contact](#contact)
- [Acknowledgments](#acknowledgments)
- [License](#license)

---

## Software Architecture

![OliveSmart (OLV-5) Microservices Architecture](assets/architecture_olv5.png)

![OliveSmart (OLV-5) BPMN 2.0 Processes P1, P2 & P3](assets/bpmn_processes.png)

### Services & Ports

| Service | Stack | Port | Store | Responsibility |
|---|---|---:|---|---|
| `frontend` | Angular 19 + Nginx | `3000` | — | PostGIS map, forecasts, SHAP, ML Lab & provenance UI |
| `api-gateway` | Spring Cloud Gateway | `8080` | Redis (`6379`) | JWT validation, RBAC, CORS & rate limiting |
| `keycloak` | Keycloak 26.0 | `8180` | `keycloak_db` | OAuth2/OIDC realm `OliveSmart` & `parcel_ids` claims |
| `config-server` / `eureka-server` | Spring Cloud | `8888` / `8761` | `config-repo/` | Centralized config & service discovery |
| `farm-service` | Spring Boot + PostGIS | `8081` | `farm_db` | Farms, GeoJSON parcels (`EPSG:4326`) & ownership |
| `harvest-record-service` | Spring Boot 3.4 | `8082` | `harvest_db` | Harvest declarations & agronomic validation |
| `yield-feature-service` | Spring Boot 3.4 | `8083` | `feature_db` | Leak-free (`< forecast_date`) feature assembly & provenance |
| `yield-forecast-service` | Spring Boot 3.4 | `8084` | `forecast_db` | Async `202 Accepted` jobs, CQR bounds & SHAP persistence |
| `harvest-planning-service` | Spring Boot 3.4 | `8085` | `planning_db` | `PRUDENT / MEDIAN / OPTIMISTIC` plans & `>15%` gap alerts |
| `notification-service` | Spring Boot + SMTP | `8086` | `notif_db` | Idempotent alerts (`FORECAST_READY`, `PLAN_GAP`) & MailHog |
| `yield-ml-worker` | Python 3.11 + FastAPI | `127.0.0.1:8090` | MinIO / MLflow | Inference (`catboost-v2`), CQR, SHAP, EO COG & training |
| `rabbitmq` | RabbitMQ 3.13 | `5672` / `15672` | Volume | Topic exchange `olive.events` + DLQ `olive.dlq` |
| `minio` / `mlflow` | S3 + Registry | `9000` / `5000` | Volumes | Artifact storage & experiment tracking |
| `prometheus` / `grafana` / `zipkin` | Observability | `9090` / `3001` / `9411` | Volumes | Metrics, dashboards & distributed tracing |

---

## Swagger & API Documentation

- **ML Worker Swagger UI:** `http://localhost:8090/docs`
- **API Gateway Base URL:** `http://localhost:8080/api`
- **Domain Services Swagger UI:** `http://localhost:<port>/swagger-ui.html` (`8081`–`8086`)

![Swagger UI — ML Worker Endpoints](assets/swagger_ml_endpoints.png)

### Key REST & AMQP Endpoints

| Protocol / Method | Endpoint / Routing Key | Access | Purpose |
|---|---|---|---|
| `POST` | `/api/parcels` | `FARMER`, `AGRONOMIST`, `ADMIN` | Create a PostGIS parcel polygon |
| `GET` | `/api/parcels/{id}` | `ParcelGuard` | Fetch parcel (checks `parcel_ids` JWT claim) |
| `POST` | `/api/harvests/{id}/validate` | `AGRONOMIST`, `ADMIN` | Validate harvest & check `>15%` plan gap |
| `POST` | `/api/yield-forecasts` | Authenticated | Assemble leak-free features; return `202 Accepted` |
| `GET` | `/api/yield-forecasts/{id}` | `ParcelGuard` | Retrieve estimate, 90% CQR bounds, SHAP & provenance |
| `GET` | `/api/plans/{campaign}` | Authenticated | Fetch `PRUDENT / MEDIAN / OPTIMISTIC` harvest plans |
| `GET` | `/api/ml/experiments/summary` | Authenticated | Live benchmarks, ablations & CQR calibration report |
| `POST` | `/api/ml/train` | `DATA_SCIENTIST`, `ADMIN` | Trigger async retraining pipeline (`202 Accepted`) |
| `AMQP` | `yield.forecast.requested` | `olive.events` | Forecast job dispatched to `yield-ml-worker` |
| `AMQP` | `yield.forecast.completed` | `olive.events` | Broadcasts estimate, CQR bounds, SHAP, area & region |
| `AMQP` | `harvest.recorded.validated` | `olive.events` | Triggers `PLAN_GAP` reconciliation in planning service |

---

## Platform Preview

The **Angular 19 + Leaflet** web interface combines geospatial parcel monitoring, asynchronous yield forecasting, and explainable ML analytics in a single workspace:

- **Interactive Parcel Map (PostGIS):** Visualizes parcel polygons (`EPSG:4326`), region filters, and live **Sentinel-2** / **WaPOR v3** provenance badges (`LIVE` / `FALLBACK` / `PROXY`).
- **Forecast & CQR Panel:** Displays point yield estimates (`kg/ha`), calibrated **90% Conformalized Quantile Regression** bounds, and **Prudent / Median / Optimistic** harvest scenarios.
- **SHAP & ML Lab:** Breaks down per-parcel feature drivers alongside live benchmark metrics and one-click retraining (restricted to `DATA_SCIENTIST` / `ADMIN`).

![OliveSmart Angular 19 Dashboard](softwarex/figures/fig4_angular_dashboard.png)

---

## Getting Started & Usage

1. **Prerequisites:** Docker Engine `>= 24`, Docker Compose v2, Git, and `16 GB` RAM recommended (`8 GB` supported via `COMPOSE_PARALLEL_LIMIT=2`; core 18 containers measured at **2.51 GiB**).
2. **Clone the repository:**
   ```bash
   git clone https://github.com/nassim-lazaar/OliveSmart-OLV5.git
   cd OliveSmart-OLV5
   ```
3. **Configure environment variables:**
   ```bash
   cp .env.example .env
   ```
4. **Build and start the stack:**
   ```bash
   docker compose build
   docker compose up -d
   docker compose ps
   docker compose logs -f api-gateway yield-forecast-service yield-ml-worker
   ```
5. **Access URLs:**
   - Dashboard: `http://localhost:3000`
   - API Gateway: `http://localhost:8080/api`
   - ML Worker Swagger: `http://localhost:8090/docs`
   - Keycloak (`OliveSmart` realm): `http://localhost:8180`
   - RabbitMQ / MLflow: `http://localhost:15672` · `http://localhost:5000`
   - Prometheus / Grafana / Zipkin: `http://localhost:9090` · `http://localhost:3001` · `http://localhost:9411`
6. **Demo Keycloak Accounts:**

   | Username | Role | Scope |
   |---|---|---|
   | `admin` | `ADMIN` | Full platform & ML Lab access |
   | `data_scientist` | `DATA_SCIENTIST` | Metrics summary & `POST /api/ml/train` |
   | `agronomist1` | `AGRONOMIST` | Parcel management & harvest validation |
   | `farmer1` | `FARMER` | Parcel-scoped (`parcel_ids` JWT claim) |

7. **Run the end-to-end demo verifier:**
   ```powershell
   .\scripts\e2e_demo.ps1
   ```
8. **Stop the stack:**
   ```bash
   docker compose down
   ```

---

## ML Evaluation & Code Quality

| Track | Model / Setup | Key Verified Metrics |
|---|---|---|
| **Track A** (Real Data: FAOSTAT + 6-basin NASA POWER) | `Attn-BiGRU` (Drought-Asym L1) + `True_CQR` | **`-47%` MAE** vs. Ridge (`408.3 kg/ha`) · **`100%`** drought coverage |
| **Track B** (Live Worker: semi-synthetic `n=2,430`) | `catboost-v2` + conformal shift | MAE **`272.22 kg/ha`** · RMSE **`378.31`** · R² **`0.8729`** · Coverage **`94.44%`** |

- **SonarQube Cloud:** Quality Gate **Passed** · **70.4%** overall / **84.48%** new code coverage · **0.7%** duplication · **Security Rating A** (`0` hotspots).
- **Automated Test Suites:** Maven **`11/11`** · Pytest **`47/47`** · Angular Jest **`46/46`** (`10/10` suites, `79.23%` statements).
- **CI/DevSecOps:** GitHub Actions & Jenkins run JaCoCo, Ruff, Semgrep (`p/owasp-top-ten`), Trivy, and CycloneDX SBOM generation.

---

## Contributing

1. **Fork** the repository.
2. **Create** a feature branch (`git checkout -b feat/your-feature`).
3. **Commit** your changes (`git commit -m "feat: add your feature"`).
4. **Push** to the branch (`git push origin feat/your-feature`).
5. **Open** a Pull Request.

## Contributors

- **Nassim Lazaar** — EMSI Marrakech (5IIR / 2DSI) · `nassimlazaar7@gmail.com`
- **Rania Et-Thami** — EMSI Marrakech (5IIR / 2DSI) · `ktearan@gmail.com`
- **Jad Charif Chakiri** — EMSI Marrakech (5IIR / 2DSI) · `chakirijad3@gmail.com`

### Academic Supervision

- **Pr. Mohamed Lachgar** ([ResearchGate](https://www.researchgate.net/profile/Mohamed-Lachgar))
- **Pr. Oumayma Ouedrhiri**

## Contact

- **Email:** `nassimlazaar7@gmail.com`
- **Repository:** [github.com/nassim-lazaar/OliveSmart-OLV5](https://github.com/nassim-lazaar/OliveSmart-OLV5)

## Acknowledgments

- **EMSI Marrakech**
- **FAO** (FAOSTAT / WaPOR v3)
- **NASA POWER**
- **Element84 / ESA Sentinel-2 L2A**

## License

Released under the **MIT License** — see [`./LICENSE`](./LICENSE).
Companion paper: [`softwarex/OliveSmart_SoftwareX.tex`](softwarex/OliveSmart_SoftwareX.tex).
