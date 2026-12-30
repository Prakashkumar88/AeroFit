# AeroFit

An event-driven Spring Boot microservices fitness tracker with OAuth2/OIDC authentication via Keycloak, asynchronous Apache Kafka processing, and Google Gemini workout guidance.

---

## 1. Problem Statement

Personal workout trackers often couple user authentication, workout persistence, and third-party LLM coaching into a single synchronous request path. If the AI provider stalls or rate-limits, logging a workout fails or times out; if client headers are trusted blindly, users can access other athletes' records. AeroFit separates identity management, synchronous workout storage, asynchronous AI recommendation generation, and strict JWT ownership enforcement behind a reactive API gateway.

---

## 2. Key Features

### Implemented & Verified Locally
- **OAuth 2.0 + OIDC PKCE Authentication (`S256`):** React SPA authenticates via Keycloak (`fitness-app` realm), keeps access tokens in memory via Redux Toolkit, handles `401` session expiry cleanly, and supports RP-initiated logout.
- **Zero-Trust API Gateway & Downstream Verification:** Spring Cloud Gateway strips untrusted `X-User-ID` and `X-Internal-Service-Token` headers, validates JWT signature/issuer/audience/subject, triggers just-in-time profile sync into `userservice`, propagates `X-Correlation-ID`, and forwards Bearer tokens so `userservice`, `activityservice`, and `aiservice` independently enforce resource ownership (`jwt.sub == resource.userId`).
- **Asynchronous Kafka Event Pipeline:** Persisting a workout in `activityservice` (`fitnessMicroDB`) immediately emits a versioned `ActivityCreatedEvent` (keyed by `userId`, `JacksonJsonSerializer`) to Apache Kafka (`activity-events`), keeping workout tracking isolated from AI latency.
- **Resilient AI Coaching Integration:** `aiservice` enforces idempotency via a unique MongoDB index on `recommendations.activityId`, calls Google Gemini (`gemini-3-flash-preview` via `WebClient` with JSON schema output, non-medical coaching guardrails, `30s` timeout, `4096` max output tokens), retries transient errors with `DefaultErrorHandler`, routes exhausted failures to `activity-events.DLT`, and exposes `POST /api/activities/{activityId}/retry-ai` for user-initiated recovery.
- **Full Recommendation Lifecycle UX & Kinetic Telemetry UI:** Split-screen PKCE landing page ([LandingPage.jsx](fitness-app-frontend/src/components/LandingPage.jsx)), real workout totals (`Total Workouts`, `Active Time`, `Energy Burned`, `Avg Duration`), 7-session energy & training-mix analytics ([WorkoutAnalytics.jsx](fitness-app-frontend/src/components/WorkoutAnalytics.jsx)), filterable/sortable history cards with `kcal/min` burn rates, SVG intensity gauge, copyable coaching insights, `PENDING`/`PROCESSING`/`COMPLETED`/`FAILED`/`QUEUE_FAILED` state machine, auto-polling, legacy-document fallback, and `/profile` view backed by `GET /api/users/me`.
- **Containerized Dev Stack & Prod Preflight:** 11-container non-root Docker Compose dev stack (`postgres`, `mongo`, `kafka` KRaft, `keycloak`, `eureka`, `configserver`, `userservice`, `activityservice`, `aiservice`, `gateway`, `frontend` Nginx) verified end-to-end, plus [neon-prod-schema.sql](deploy/postgres/neon-prod-schema.sql) and [preflight-prod.sh](deploy/preflight-prod.sh) for single-command production readiness checks.

### Planned / Not Yet Live in Public Production
- Public single-VM HTTPS deployment with Caddy Let's Encrypt certificates and external Neon PostgreSQL + MongoDB Atlas ([AEROFIT_CLOUD_PLAN.md](AEROFIT_CLOUD_PLAN.md)).
- Applying [neon-prod-schema.sql](deploy/postgres/neon-prod-schema.sql) against your live Neon PostgreSQL instance before booting `userservice` with `ddl-auto: validate`.
- Confirming live GitHub Actions runner results on the pushed repository (`origin/main`).

---

## 3. High-Level Architecture

```mermaid
flowchart LR
    Browser["User Browser (React SPA)"] -->|HTTP or HTTPS| Edge["Nginx Container / Caddy TLS Edge"]
    Browser -->|OIDC PKCE S256| KC["Keycloak 26.8.4"]
    Edge -->|Static dist/| SPA["React Bundle (SPA)"]
    Edge -->|Proxy /api/**| GW["API Gateway (8080, WebFlux)"]

    GW -->|Verify JWT + JIT Sync| US["User Service (8081)"]
    GW -->|Route + Forward JWT| AS["Activity Service (8082)"]
    GW -->|Route + Forward JWT| AI["AI Service (8083)"]

    AS -->|Internal Token Validate| US
    US -->|JPA| PG[("PostgreSQL (neondb)")]
    AS -->|Mongo Driver| MDB1[("MongoDB (fitnessMicroDB)")]
    AS -->|Kafka Producer| KFK["Apache Kafka 4.3.1 (KRaft)"]
    KFK -->|Kafka Consumer| AI
    KFK -->|Retry Exhausted| DLT["activity-events.DLT"]
    AI -->|HTTPS JSON Schema| GEM["Google Gemini REST API"]
    AI -->|Mongo Driver| MDB2[("MongoDB (aiRecommendations)")]

    EUR["Eureka Server (8761)"] -.->|Service Discovery| GW
    EUR -.->|Service Discovery| US
    EUR -.->|Service Discovery| AS
    EUR -.->|Service Discovery| AI
    CFG["Config Server (8888)"] -.->|Centralized Config| GW
    CFG -.->|Centralized Config| US
    CFG -.->|Centralized Config| AS
    CFG -.->|Centralized Config| AI
```

---

## 4. Technology Stack

| Layer | Technologies Used |
| :--- | :--- |
| **Frontend** | React `19.2.0`, Vite `7.3.1`, Redux Toolkit `^2.11.2`, React Router `^7.13.1`, `react-oauth2-code-pkce` `^1.24.0`, Axios `^1.13.6`, Nginx (`nginxinc/nginx-unprivileged:1.27-alpine`) |
| **Backend Services** | Java `21`, Spring Boot `4.0.1` (`eureka`, `userservice`, `activityservice`, `aiservice`) & `4.0.2` (`configserver`, `gateway`), Spring Cloud `2025.1.0` (Gateway WebFlux, Config Server, Netflix Eureka) |
| **Security & Identity** | Keycloak `26.8.4` (`oauth2-pkce-client`), Spring Security OAuth2 Resource Server (JWT signature, `exp`/`nbf`, `iss`, `sub`, `aud`/`azp`) |
| **Messaging** | Apache Kafka `4.3.1` (KRaft mode, no ZooKeeper), Spring Kafka (`JacksonJsonSerializer`, `ErrorHandlingDeserializer`, `DefaultErrorHandler`, `.DLT`) |
| **Databases** | PostgreSQL (`postgres:17-alpine` local dev; Neon PostgreSQL planned prod), MongoDB (`mongo:8.0` local dev; MongoDB Atlas M0 planned prod) |
| **AI Integration** | Spring WebFlux `WebClient` REST integration calling Google Gemini `generateContent` (`gemini-3-flash-preview` default) |
| **Infrastructure & CI/CD** | Docker multi-stage non-root builds (`eclipse-temurin:21-jre-alpine`, `node:24-alpine`), Docker Compose, Caddy `2.9-alpine` (prod template), GitHub Actions ([ci.yml](.github/workflows/ci.yml), [cd.yml](.github/workflows/cd.yml)) |

---

## 5. Microservice Responsibilities

| Service | Port | Data Store | Responsibility |
| :--- | :---: | :--- | :--- |
| **`eureka`** | `8761` | None | Service registry (`response-cache-update-interval-ms: 5000`) |
| **`configserver`** | `8888` | Classpath `config/*.yaml` | Serves environment-parameterized `default` and `prod` YAML profiles (`native` mode) |
| **`gateway`** | `8080` | None | CORS, OAuth2 JWT validation, `KeycloakUserSyncFilter` JIT sync, `X-Correlation-ID` propagation, header stripping, idempotent `GET` retries |
| **`userservice`** | `8081` | PostgreSQL (`users`) | Canonical user profile storage (`keycloakId`), `/api/users/me`, internal `/validate` guard via `X-Internal-Service-Token` |
| **`activityservice`** | `8082` | MongoDB (`fitnessMicroDB`) | Workout CRUD (`activities`), Bean Validation, `UserValidationService`, `ActivityCreatedEvent` producer, `/retry-ai` trigger |
| **`aiservice`** | `8083` | MongoDB (`aiRecommendations`) | Consumes `activity-events`, idempotent `Recommendation` persistence (`PENDING`/`PROCESSING`/`COMPLETED`/`FAILED`), Gemini REST calls |
| **`fitness-app-frontend`** | `5173` (Vite) / `8080` (Nginx) | Browser `sessionStorage` + Redux memory | PKCE login, workout dashboard, recommendation polling & retry UX, athlete profile |

---

## 6. Authentication & Authorization Flow

```mermaid
sequenceDiagram
    actor User
    participant SPA as React SPA
    participant KC as Keycloak (OIDC PKCE)
    participant Edge as Nginx / Caddy
    participant GW as API Gateway
    participant US as User Service

    User->>SPA: Click Login / Sign Up
    SPA->>KC: GET /protocol/openid-connect/auth (PKCE S256)
    User->>KC: Authenticate (OIDC)
    KC-->>SPA: Redirect with authorization code
    SPA->>KC: POST /protocol/openid-connect/token (code_verifier)
    KC-->>SPA: Access JWT (iss, sub, aud=oauth2-pkce-client, email)
    SPA->>Edge: GET /api/activities (Authorization: Bearer JWT)
    Edge->>GW: Proxy /api/activities (strip untrusted headers)
    GW->>KC: Fetch JWKS over internal Docker DNS (keycloak:8080)
    GW->>GW: Validate signature, iss, aud, azp, exp; set X-Correlation-ID
    GW->>US: GET /api/users/{sub}/validate (+ X-Internal-Service-Token)
    alt First Login (User Not Synced)
        GW->>US: POST /api/users/register (claims from verified JWT)
        US-->>GW: UserResponse (no password field)
    end
    GW-->>SPA: Routed API Response
```

- **No password exposure:** `UserResponse` never returns `password`; `userservice` stores a non-credential `"OIDC_MANAGED"` placeholder while legacy column compatibility exists.
- **Public security boundaries:** Gateway denies `/api/users/*/validate` (`403`) and `/actuator/**` externally; Nginx and Caddy return `404` on `/actuator*`. Each downstream service independently validates JWTs and enforces `jwt.sub == resource.userId` (`403` on mismatch).

---

## 7. Kafka Event & AI Recommendation Flow

```mermaid
sequenceDiagram
    participant SPA as React SPA
    participant GW as API Gateway
    participant AS as Activity Service
    participant MDB_A as MongoDB (activities)
    participant KFK as Kafka (activity-events)
    participant AI as AI Service
    participant GEM as Gemini API
    participant MDB_R as MongoDB (recommendations)

    SPA->>GW: POST /api/activities
    GW->>AS: Forward request + Bearer JWT
    AS->>MDB_A: Save Activity (userId = jwt.sub)
    AS->>KFK: Publish ActivityCreatedEvent v1 (key = userId)
    AS-->>SPA: 201 Created (aiProcessingStatus = PENDING or QUEUE_FAILED)

    KFK-->>AI: Consume ActivityCreatedEvent
    AI->>AI: Validate event v1 & claim activityId (unique index)
    AI->>MDB_R: Upsert status = PROCESSING
    AI->>GEM: POST generateContent (structured JSON schema, 30s timeout)
    alt Gemini Valid Structured JSON
        GEM-->>AI: JSON (summary, observations, improvements, recovery, safety)
        AI->>MDB_R: Save status = COMPLETED
    else Transient Timeout / 429 Rate Limit / 5xx
        AI->>MDB_R: Save status = PENDING + errorReason
        AI-->>KFK: Throw TemporaryAiException -> DefaultErrorHandler retry -> .DLT
    else Invalid JSON / MAX_TOKENS / 401 / Quota Exhausted
        AI->>MDB_R: Save status = FAILED + sanitized errorReason
        AI-->>KFK: Throw PermanentAiException -> activity-events.DLT (non-retryable)
    end

    SPA->>GW: Poll GET /api/recommendations/activity/{id}
    GW->>AI: Forward request (owner verified)
    AI-->>SPA: 404 while creating, or 200 (PENDING/PROCESSING/COMPLETED/FAILED)
```

---

## 8. API Overview (Routed via Gateway `/api/**`)

| Endpoint | Method | Auth / Ownership | Purpose |
| :--- | :---: | :--- | :--- |
| `/api/users/me` | `GET` | JWT `sub` | Fetch authenticated user's profile from `userservice` |
| `/api/users/{userId}` | `GET` | JWT `sub == userId` | Fetch profile by Keycloak subject (`403` otherwise) |
| `/api/users/register` | `POST` | JWT `sub` | JIT profile creation/sync (used by Gateway; validates JWT claims) |
| `/api/users/{userId}/validate` | `GET` | **Blocked at Gateway** (`403`); Internal token required | Internal existence check called by `gateway` & `activityservice` |
| `/api/activities` | `POST` | JWT `sub` | Validate & save workout (`duration` `1–1440`, `caloriesBurned` `0–50000`), emit Kafka event |
| `/api/activities` | `GET` | JWT `sub` | List authenticated user's workouts sorted newest-first |
| `/api/activities/{activityId}` | `GET` | JWT `sub == activity.userId` | Fetch single workout (`403` on non-owner, `404` if missing) |
| `/api/activities/{activityId}/retry-ai` | `POST` | JWT `sub == activity.userId` | Re-publish `ActivityCreatedEvent` (`202 Accepted`) for `FAILED`/`QUEUE_FAILED` recovery |
| `/api/recommendations/activity/{activityId}` | `GET` | JWT `sub == recommendation.userId` | Fetch recommendation and processing status (`403` on non-owner) |
| `/api/recommendations/user/{userId}` | `GET` | JWT `sub == userId` | List user recommendations |

---

## 9. Deployment Architecture (Local Dev vs. Single-VM HTTPS Target)

```mermaid
flowchart TB
    Internet["Client Browser"] -->|"Dev: :3000 & :8181 | Prod: :80/:443"| Proxy["Dev: Nginx :8080 | Prod: Caddy TLS Edge"]
    subgraph VM["Single Docker Host (aerofit-net internal bridge)"]
        Proxy -->|"/"| FE["frontend (nginx-unprivileged)"]
        Proxy -->|"/api/**"| GW["gateway (:8080)"]
        Proxy -->|"Prod auth.<domain>"| KC["keycloak (:8080)"]
        GW --> US["userservice (:8081)"]
        GW --> AS["activityservice (:8082)"]
        GW --> AI["aiservice (:8083)"]
        AS --> KFK["kafka (:9092 KRaft)"]
        KFK --> AI
        EUR["eureka (:8761)"]
        CFG["configserver (:8888)"]
        PG[("postgres (dev only)")]
        MG[("mongo (dev only)")]
    end
    US -.->|"Prod TLS"| NEON[("Neon PostgreSQL Free")]
    AS -.->|"Prod TLS"| ATLAS[("MongoDB Atlas M0")]
    AI -.->|"HTTPS"| GEM["Google Gemini API"]
```

- **Local Docker Dev (`docker-compose.yml` + `docker-compose.dev.yml`):** Includes local `postgres:17-alpine` and `mongo:8.0`, binding only `127.0.0.1:3000` (frontend) and `127.0.0.1:8181` (Keycloak).
- **Planned Single-VM HTTPS Prod (`docker-compose.yml` + `docker-compose.prod.yml`):** Uses Caddy `2.9-alpine` (`deploy/caddy/Caddyfile`) for Let's Encrypt TLS, external Neon PostgreSQL + MongoDB Atlas URIs, `SPRING_PROFILES_ACTIVE=prod` (fail-fast without `localhost` defaults), and container `mem_limit` caps. *Not yet verified on a public VM.*

---

## 10. Setup Instructions

### Required Software
- **Docker path (recommended):** Docker Engine + Docker Compose plugin (`v2+`)
- **Local IDE / source builds:** Java `21` (Temurin), Node.js `24` + `npm`, and Maven (`./mvnw` in each module; note there is **no root `pom.xml`**)

### Required & Optional Environment Variables
Copy `.env.example` to `.env` (never commit `.env`):

```bash
cp .env.example .env
chmod 600 .env
```

- **Required for live AI generation:** `GEMINI_KEY` (and `GEMINI_URL` or `GEMINI_BASE_URL` + `GEMINI_MODEL`). Without `GEMINI_KEY`, workouts still persist cleanly and recommendations mark `FAILED`.
- **Required for production (`prod` profile):** `APP_DOMAIN`, `AUTH_DOMAIN`, `INTERNAL_SERVICE_SECRET`, `KEYCLOAK_ADMIN`, `KEYCLOAK_ADMIN_PASSWORD`, `USER_DB_URL`, `USER_DB_USERNAME`, `USER_DB_PASSWORD`, `ACTIVITY_MONGODB_URI`, `AI_MONGODB_URI`, `CORS_ALLOWED_ORIGINS`.
- Full variable catalog: [AEROFIT_ENVIRONMENT.md](AEROFIT_ENVIRONMENT.md).

### Option A: Docker Compose Setup (Verified Working)

```bash
# 1. Validate configuration
docker compose -f docker-compose.yml -f docker-compose.dev.yml config -q

# 2. Build and start all 11 containers (postgres, mongo, kafka, keycloak, eureka, configserver, 3 services, gateway, frontend)
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --build --wait

# 3. Check container health
docker compose -f docker-compose.yml -f docker-compose.dev.yml ps
```

Open **`http://localhost:3000/`** (Keycloak runs at `http://localhost:8181/`).

```bash
# Stop stack cleanly
docker compose -f docker-compose.yml -f docker-compose.dev.yml down
```

### Option B: Local IDE / CLI Development Setup
1. Start Kafka (`9092`) and Keycloak (`8181`) via Compose:
   ```bash
   docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d kafka keycloak
   ```
2. Provide PostgreSQL (`USER_DB_URL`, `USER_DB_USERNAME`, `USER_DB_PASSWORD`), MongoDB (`ACTIVITY_MONGODB_URI`, `AI_MONGODB_URI`), and optional `GEMINI_KEY` environment variables.
3. Start Spring Boot modules in order (`eureka` → `configserver` → `userservice`, `activityservice`, `aiservice` → `gateway`) using `./mvnw spring-boot:run` in each folder (or IntelliJ IDEA).
   *(Note on macOS: if `./mvnw` is quarantined by macOS Gatekeeper, clear the attribute or invoke the cached Maven binary in `~/.m2/wrapper/dists`.)*
4. Start the React frontend:
   ```bash
   npm --prefix fitness-app-frontend ci
   npm --prefix fitness-app-frontend run dev
   ```
   Open `http://localhost:5173/`.

---

## 11. Testing & Verification

| Suite | Command | Verified Result |
| :--- | :--- | :--- |
| **Backend unit, security & WebMvc/WebFlux tests** | Run `./mvnw -B test` in each module (`eureka`, `configserver`, `gateway`, `userservice`, `activityservice`, `aiservice`) | `93/93` passed (`1` + `1` + `15` + `25` + `23` + `28`), `0` failed, `0` skipped (offline, no real DB/Gemini) |
| **Live Kafka broker integration check** *(needs broker on `localhost:9092`)* | `./mvnw -f aiservice/pom.xml test -Dtest=KafkaBrokerIntegrationIT` | `1/1` passed (verified earlier against local Kafka `4.3.1`) |
| **Frontend lint, tests & production build** | `npm --prefix fitness-app-frontend ci && npm --prefix fitness-app-frontend run lint && npm --prefix fitness-app-frontend test && npm --prefix fitness-app-frontend run build` | ESLint `0`, `11/11` Node/`react-dom/server` tests passed, Vite build succeeded (`482ms`) |
| **Live Docker E2E & failure checks** | Automated PKCE `S256` flow against running Compose stack (`http://localhost:3000` + `:8181`) | Passed Steps 1–13 (`COMPLETED` Gemini recommendation, cross-user `403`, `401` rejections, idempotent `/retry-ai`, restart recovery) |

Detailed logs and reports: [AEROFIT_VERIFICATION.md](AEROFIT_VERIFICATION.md) and [AEROFIT_PRODUCTION_VERIFICATION.md](AEROFIT_PRODUCTION_VERIFICATION.md).

---

## 12. CI/CD & Cloud Deployment

- **CI ([.github/workflows/ci.yml](.github/workflows/ci.yml)):** Change-aware single workflow with build matrix (Java `21`, Node `24`, `apache/kafka:4.3.1` service for `KafkaBrokerIntegrationIT`, Compose `config -q`, and Docker image builds). Security-critical modules remain mandatory on backend/config edits; docs-only edits skip heavy builds.
- **CD ([.github/workflows/cd.yml](.github/workflows/cd.yml)):** Manual `workflow_dispatch` SSH deployment to a single VM using immutable GHCR commit-SHA tags (`build-and-deploy` and `rollback-to-tag`), strict SSH host-key verification, pre-rollout Compose validation, and no automatic deploys until target host provisioning is confirmed.
- **Cloud Plan & Runbooks:** [AEROFIT_DEPLOYMENT.md](AEROFIT_DEPLOYMENT.md), [AEROFIT_CICD.md](AEROFIT_CICD.md), and [AEROFIT_CLOUD_PLAN.md](AEROFIT_CLOUD_PLAN.md). *(Workflows passed local YAML/command checks and are pushed to GitHub; confirm live runner execution in the Actions tab.)*

---

## 13. Screenshots

No screenshot image files are stored in the repository yet (UI states were verified locally in Brave and via server-rendered component tests).

---

## 14. Engineering Decisions & Trade-Offs

- **Microservices Preserved with Bounded Scope:** Kept `eureka`, `configserver`, `gateway`, `userservice`, `activityservice`, and `aiservice` for clean domain boundaries (`~2.75 GiB` idle / `~3.60 GiB` warmed across 9 containers), with explicit Eureka 5s cache refresh and Gateway idempotent `GET` retries to reduce rolling-restart `503`/`500` errors. Trade-off: requires a `6–8+ GB` VM (e.g., OCI Always Free A1) rather than `1 GB` micro tiers.
- **Direct REST `WebClient` vs. Heavy AI Frameworks:** Integrated Gemini REST directly with `responseSchema` validation instead of adding LangChain/RAG/vector DBs, avoiding extra memory and failure modes.
- **Async Kafka Retries + DLT Without Outbox/Schema Registry:** Used `JacksonJsonSerializer` (`addTypeInfo=false`) + `DefaultErrorHandler` + `.DLT` + user-triggered `/retry-ai` + unique Mongo `activityId` index. Trade-off: a narrow failure window exists if MongoDB save succeeds and Kafka broker is simultaneously down (surfaced to the user as `QUEUE_FAILED`, recoverable via **Retry AI Analysis**).
- **Separate Public Issuer vs. Internal JWKS URI:** Services verify `iss` against public `KEYCLOAK_ISSUER_URI` while fetching signing keys over `aerofit-net` (`http://keycloak:8080/.../certs`), preserving full JWT validation without hairpin TLS calls.

---

## 15. Known Limitations

- **Deployment Readiness Status:** **`CONDITIONALLY READY`** — local Docker stack is verified end-to-end and production bootstrap helpers ([neon-prod-schema.sql](deploy/postgres/neon-prod-schema.sql), [preflight-prod.sh](deploy/preflight-prod.sh)) are in place; public Caddy HTTPS, live Neon PostgreSQL / MongoDB Atlas prod connectivity, credential rotation, and live GitHub Actions runner verification remain pending until VM provisioning.
- **Browser Automation & Client Tests:** Automated frontend tests (`11/11`) verify Redux/API/state rendering via `react-dom/server`; interactive DOM event tests (`jsdom` + Testing Library) are not installed yet.
- **Unused MUI Dependencies:** `@mui/material`, `@emotion/react`, `@emotion/styled`, and `@fontsource/roboto` remain in `fitness-app-frontend/package.json` from initial scaffolding alongside the custom CSS theme.

---

## 16. Future Improvements

- Execute single-VM HTTPS deployment on OCI Always Free (`VM.Standard.A1.Flex`) once account capacity & domain DNS are confirmed.
- Add Neon PostgreSQL Flyway/Liquibase migrations (`users.keycloak_id` unique constraint and dropping legacy `users.password`).
- Push to GitHub and verify live execution of `.github/workflows/ci.yml` and manual `.github/workflows/cd.yml`.
- Add `@testing-library/react` DOM interaction tests and clean up unused `@mui/*` dependencies.
