# AeroFit Docker & Single-VM Deployment Guide (`AEROFIT_DEPLOYMENT.md`)

> **Scope:** Containerized local development and single-VM HTTPS production deployment for AeroFit (`eureka`, `configserver`, `userservice`, `activityservice`, `aiservice`, `gateway`, `fitness-app-frontend`, `keycloak`, `kafka`, and local/external databases) without Kubernetes.

---

## 1. Container Architecture

All services run on a private Docker bridge network (`aerofit-net`) and communicate exclusively via Docker service DNS (`eureka`, `configserver`, `kafka`, `keycloak`, `gateway`, `postgres`, `mongo`) — never `localhost`.

```text
Browser
  ├── HTTPS (443) / Local HTTP (3000) ──▶ [Caddy TLS Edge (prod)] ──▶ frontend (Nginx :8080)
  │                                            │                          ├── /            -> React dist/
  │                                            │                          ├── /api/**      -> gateway:8080
  │                                            │                          └── /actuator/*  -> 404 (blocked)
  │                                            └── auth.<domain> ────────▶ keycloak:8080 (/admin -> 403)
  └── Local Dev HTTP (8181) ─────────────────────────────────────────────▶ keycloak:8080 (start-dev)

Internal aerofit-net (No public ports):
  gateway:8080 ──▶ Eureka lb://USER-SERVICE, ACTIVITY-SERVICE, AI-SERVICE
  userservice:8081      ──▶ postgres:5432 (dev) / Neon PostgreSQL (prod)
  activityservice:8082  ──▶ mongo:27017 (dev) / Atlas M0 (prod) + kafka:9092 (KRaft)
  aiservice:8083        ──▶ kafka:9092 + mongo:27017 / Atlas M0 + Google Gemini HTTPS
```

### Pinned Base & Infrastructure Images

| Component | Image | Runtime User | Notes |
| :--- | :--- | :--- | :--- |
| Java builds (stage 1) | `maven:3.9.12-eclipse-temurin-21-alpine` | build-time | Matches repo Maven wrapper `3.9.12` + JDK 21 |
| Java runtimes (stage 2) | `eclipse-temurin:21-jre-alpine` | `appuser` (non-root) | Minimal JRE + `curl` healthcheck |
| Frontend build (stage 1) | `node:24-alpine` | build-time | Matches verified Node `v24.18.0` (`npm ci && npm run build`) |
| Frontend serving (stage 2) | `nginxinc/nginx-unprivileged:1.27-alpine` | `nginx` (UID 101, non-root) | Serves SPA + proxies `/api/` -> `gateway:8080` |
| Event streaming | `apache/kafka:4.3.1` | image default | Single-node KRaft mode (`broker,controller`, no ZooKeeper) |
| Identity provider | `quay.io/keycloak/keycloak:26.8.4` | image default | Imports `keycloak/fitness-app-realm.json` (`oauth2-pkce-client`) |
| Local dev PostgreSQL | `postgres:17-alpine` | `postgres` | Dev only (`docker-compose.dev.yml`) |
| Local dev MongoDB | `mongo:8.0` | `mongodb` | Dev only (`docker-compose.dev.yml`) |
| Production TLS edge | `caddy:2.9-alpine` | root/caddy | Prod only (`docker-compose.prod.yml`), auto Let's Encrypt |

### Built Image Sizes (Measured Locally on ARM64)

- `aerofit-frontend`: `76.5 MB`
- `aerofit-configserver`: `380 MB`
- `aerofit-gateway`: `430 MB`
- `aerofit-eureka`: `448 MB`
- `aerofit-userservice`: `467 MB`
- `aerofit-aiservice`: `493 MB`
- `aerofit-activityservice`: `496 MB`

---

## 2. Required Environment Variables & Secrets Hygiene

Copy `.env.example` to `.env` before running Compose:

```bash
cp .env.example .env
chmod 600 .env
```

> **Important Security Notice:** `.env` files are plain text and do **not** provide encryption. Never commit `.env` to Git (`.gitignore` already excludes `.env` and `.env.*`), rotate any exposed credentials, and inject secrets securely via host file permissions or CI/CD secret managers.

| Variable | Dev Default / Example | Production Requirement |
| :--- | :--- | :--- |
| `APP_DOMAIN` | `localhost` (unused in dev) | Public app domain for Caddy HTTPS (e.g. `aerofit.example.com`) |
| `AUTH_DOMAIN` | `localhost` (unused in dev) | Public Keycloak domain for Caddy HTTPS (e.g. `auth.aerofit.example.com`) |
| `FRONTEND_PORT` / `KEYCLOAK_PORT` | `3000` / `8181` | Unused in prod (Caddy owns `80`/`443`) |
| `VITE_API_BASE_URL` | `/api` | `/api` (baked at `docker build` via Nginx `/api/` proxy) |
| `VITE_KEYCLOAK_URL` | `http://localhost:8181` | `https://${AUTH_DOMAIN}` (baked into frontend bundle) |
| `VITE_REDIRECT_URI` | `http://localhost:3000/` | `https://${APP_DOMAIN}/` (must match Keycloak client `redirectUris`) |
| `KEYCLOAK_ISSUER_URI` | `http://localhost:8181/realms/fitness-app` | `https://${AUTH_DOMAIN}/realms/fitness-app` (matches token `iss`) |
| `KEYCLOAK_JWK_SET_URI` | `http://keycloak:8080/realms/fitness-app/protocol/openid-connect/certs` | Internal Docker DNS JWKS endpoint (`keycloak:8080`) |
| `KEYCLOAK_ADMIN` / `KEYCLOAK_ADMIN_PASSWORD` | Placeholder in `.env.example` | Strong admin credentials (keep `/admin` blocked on Caddy) |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:3000,http://localhost:5173` | `https://${APP_DOMAIN}` |
| `INTERNAL_SERVICE_SECRET` | Random 32-byte hex | Required (`openssl rand -hex 32`), `REQUIRE_INTERNAL_TOKEN=true` |
| `USER_DB_URL` / `_USERNAME` / `_PASSWORD` | `jdbc:postgresql://postgres:5432/neondb` | Managed Neon PostgreSQL TLS URI + credentials |
| `ACTIVITY_MONGODB_URI` / `AI_MONGODB_URI` | `mongodb://mongo:27017/...` | Managed MongoDB Atlas URIs (`fitnessMicroDB`, `aiRecommendations`) |
| `GEMINI_KEY` | Placeholder | Server-side Google Gemini API key (`aiservice` only) |
| `KAFKA_BOOTSTRAP_SERVERS` | `kafka:9092` | `kafka:9092` |

### Why Issuer Consistency Works Inside Docker

1. Browser obtains tokens from the **public** Keycloak URL (`http://localhost:8181` in dev; `https://${AUTH_DOMAIN}` in prod), so the JWT `iss` claim matches `KEYCLOAK_ISSUER_URI`.
2. Backend services validate signatures against Keycloak over the **internal Docker network** via `KEYCLOAK_JWK_SET_URI=http://keycloak:8080/realms/fitness-app/protocol/openid-connect/certs`, while strictly verifying the `iss` claim against `KEYCLOAK_ISSUER_URI` (signature + issuer + `exp`/`nbf` + `aud`/`azp` remain fully enabled).

---

## 3. Local Development Startup & Shutdown

Local development uses [docker-compose.yml](docker-compose.yml) + [docker-compose.dev.yml](docker-compose.dev.yml), which includes local `postgres` (`postgres:17-alpine` initialized with both `neondb` and `keycloak` databases) and `mongo` (`mongo:8.0`) containers on `aerofit-net`, exposing **only** `127.0.0.1:3000` (frontend) and `127.0.0.1:8181` (Keycloak) on localhost.

### Build & Start

```bash
# Validate merged dev configuration
docker compose -f docker-compose.yml -f docker-compose.dev.yml config -q

# Build images and start all 11 services, waiting for healthchecks
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --build --wait
```

> If host ports `3000` or `8181` are already busy locally, override temporarily:
> `FRONTEND_PORT=3080 KEYCLOAK_PORT=8182 docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --wait` (add any non-default redirect URI in Keycloak if logging in interactively).

### Shutdown

```bash
# Stop containers and preserve databases/volumes
docker compose -f docker-compose.yml -f docker-compose.dev.yml down

# Stop containers AND delete local volumes (clean slate)
docker compose -f docker-compose.yml -f docker-compose.dev.yml down -v
```

---

## 4. Production Differences & Single-VM HTTPS Deployment

Production uses [docker-compose.yml](docker-compose.yml) + [docker-compose.prod.yml](docker-compose.prod.yml) + [Caddyfile](deploy/caddy/Caddyfile).

### Key Dev vs. Prod Differences

| Area | Local Dev (`docker-compose.dev.yml`) | Single-VM Prod (`docker-compose.prod.yml`) |
| :--- | :--- | :--- |
| **Databases** | Local `postgres` & `mongo` containers | External managed **Neon PostgreSQL** + **MongoDB Atlas M0** |
| **Ports exposed** | `127.0.0.1:3000`, `127.0.0.1:8181` | **Only `80` and `443` via Caddy** (`db`, `kafka`, `eureka`, `configserver`, `gateway`, `microservices` have zero host ports) |
| **TLS / HTTPS** | Plain HTTP localhost (`start-dev` on Keycloak) | Caddy automatic Let's Encrypt HTTPS (`start` + `KC_PROXY_HEADERS=xforwarded` + `KC_HOSTNAME`) |
| **Keycloak `/admin`** | Accessible on `localhost:8181` | Blocked (`403`) on public `AUTH_DOMAIN` in `Caddyfile`; use SSH tunnel when needed |
| **`userservice` profile** | `USER_JPA_DDL_AUTO=update`, internal token optional | `SPRING_PROFILES_ACTIVE=prod`, `ddl-auto=validate`, `REQUIRE_INTERNAL_TOKEN=true` |
| **Memory caps** | Host Docker defaults | Explicit `mem_limit` per container (`keycloak: 768m`, `kafka: 512m`, services: `512m`, `eureka: 384m`, `configserver: 320m`) |

### Production Startup

```bash
# 1. Initialize/align Neon PostgreSQL schema once before `ddl-auto=validate`:
psql "$USER_DB_URL" -f deploy/postgres/neon-prod-schema.sql

# 2. Validate .env values, render Keycloak prod realm, and verify Compose YAML:
./deploy/preflight-prod.sh

# 3. Build and start the full HTTPS stack (with Caddy TLS):
docker compose -f docker-compose.yml -f docker-compose.prod.yml --env-file .env up -d --build --wait
```

`./deploy/preflight-prod.sh` runs [render-prod-realm.sh](deploy/keycloak/render-prod-realm.sh) to generate the `https://${APP_DOMAIN}` realm import automatically from [fitness-app-realm.prod.template.json](deploy/keycloak/fitness-app-realm.prod.template.json).

---

## 5. Health Verification & Log Inspection

```bash
# Check container statuses & healthcheck results
docker compose -f docker-compose.yml -f docker-compose.dev.yml ps

# Verify frontend & proxy behavior (dev ports)
curl -i http://127.0.0.1:3000/                  # Expected: 200 OK (SPA HTML)
curl -i http://127.0.0.1:3000/actuator/health   # Expected: 404 (blocked externally by Nginx)
curl -i http://127.0.0.1:3000/api/activities    # Expected: 401 (Nginx -> Gateway JWT guard)
curl -i http://127.0.0.1:8181/realms/fitness-app/.well-known/openid-configuration  # Expected: 200 OK

# Inspect internal service readiness (exec inside Docker network)
docker compose -f docker-compose.yml -f docker-compose.dev.yml exec gateway curl -s http://127.0.0.1:8080/actuator/health
docker compose -f docker-compose.yml -f docker-compose.dev.yml exec eureka curl -s -H "Accept: application/json" http://127.0.0.1:8761/eureka/apps

# Tail logs across services
docker compose -f docker-compose.yml -f docker-compose.dev.yml logs -f --tail=50 gateway userservice activityservice aiservice
```

---

## 6. Resource Budget: Measured Local Usage vs. Production Estimates

### Measured Idle Usage (`docker stats --no-stream` on Docker Desktop ARM64, 11-Container Dev Stack)

> *Measured right after startup stabilization in our local smoke test (`aerofit-smoke`).*

| Container | Measured Idle Mem | Measured Idle CPU | Notes |
| :--- | :--- | :--- | :--- |
| `frontend` | `18.29 MiB` | `0.00%` | `nginxinc/nginx-unprivileged` |
| `postgres` | `30.94 MiB` | `0.03%` | Dev only (`postgres:17-alpine`) |
| `mongo` | `152.0 MiB` | `1.04%` | Dev only (`mongo:8.0`) |
| `configserver` | `209.4 MiB` | `0.26%` | Java 21 Spring Boot |
| `gateway` | `274.8 MiB` | `0.24%` | Reactive Netty + JWT decoder |
| `activityservice` | `299.7 MiB` | `1.24%` | Tomcat + Mongo + Kafka Producer |
| `eureka` | `301.8 MiB` | `0.95%` | Eureka Server |
| `kafka` | `330.6 MiB` | `3.60%` | KRaft (`KAFKA_HEAP_OPTS=-Xmx384m -Xms256m`) |
| `userservice` | `351.6 MiB` | `0.48%` | Tomcat + JPA/Hibernate + HikariCP |
| `aiservice` | `394.2 MiB` | `1.90%` | Tomcat + Kafka Consumer + WebClient |
| `keycloak` | `637.6 MiB` | `0.36%` | WildFly/Quarkus (`JAVA_OPTS_APPEND=-Xms256m -Xmx512m`) |
| **Total (9 prod-equivalent services, excluding `postgres`/`mongo`)** | **~2.75 GiB (`2,818 MiB`)** | — | Before active load & OS cache |

### Single-VM Production Estimates (4 GB RAM / 2+ vCPU Minimum Recommended)

- **JVM Heap Strategy:** All Java services use `-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:InitialRAMPercentage=25.0` so the JVM adapts automatically to container `mem_limit` (`25%` overhead reserved for Metaspace, thread stacks, Netty direct buffers, and GC).
- **Startup Memory Spikes:** Spring Boot + Hibernate (`userservice`) + Kafka broker initialization + Keycloak Quarkus startup briefly spike RSS ~15–25% above idle. Tiered `depends_on: condition: service_healthy` staggers startup (`kafka`/`keycloak`/`eureka`/`configserver` -> core services -> `gateway` -> `frontend`/`caddy`) to avoid all 8 JVMs spiking CPU simultaneously.
- **Persistent Storage Needs:** `kafka_data` (~1–2 GB), `keycloak_data` (~200 MB), `caddy_data` (~10 MB for TLS certs), plus Docker image layers (~3.5 GB total with base images). Recommend **20+ GB disk**.
- **Kafka & Keycloak Overhead:** Together they account for ~35% (~970 MiB measured) of total RAM. A **1 GB RAM free-tier VM (e.g. AWS `t2.micro`/`t3.micro`) is insufficient**; target a **4 GB+ RAM VM** (such as Oracle Cloud Always Free Ampere A1 or a 4 GB student VPS).

---

## 7. Common Errors & Troubleshooting

| Symptom | Likely Cause | Fix |
| :--- | :--- | :--- |
| `401 Invalid or expired bearer token` right after Keycloak login | `KEYCLOAK_ISSUER_URI` does not match the browser Keycloak URL (`localhost:8181` vs `AUTH_DOMAIN`) | Ensure `KEYCLOAK_ISSUER_URI` matches the external browser issuer URL while `KEYCLOAK_JWK_SET_URI` points to `http://keycloak:8080/...` |
| Brief `500`/`503` immediately after rolling container restart | Eureka Server/LoadBalancer instance cache lagging behind container IP change | Eureka uses `response-cache-update-interval-ms: 5000` + Gateway 5s fetch & idempotent `GET` `Retry`; wait ~5s after container restarts |
| AI recommendation `FAILED` with `MAX_TOKENS` / truncated JSON | Reasoning model exceeded output token budget | Default `GEMINI_MAX_OUTPUT_TOKENS` is set to `4096` (and `GEMINI_TIMEOUT_SECONDS=30`); click **Retry AI Analysis** if transient |
| `userservice` / `activityservice` fails `service_healthy` in `prod` | Missing or invalid Neon PostgreSQL / MongoDB Atlas URI in `.env` | Verify `USER_DB_URL`, `ACTIVITY_MONGODB_URI`, and `AI_MONGODB_URI` in `.env` and IP allowlists on Neon/Atlas |
| Keycloak login fails with `Invalid redirect_uri` | Opening frontend on a port/domain not listed in `fitness-app-realm.json` | Update client `oauth2-pkce-client` `redirectUris` & `webOrigins` (and `CORS_ALLOWED_ORIGINS` in `.env`) |
| `kafka` fails to format/start after changing `CLUSTER_ID` | Existing `kafka_data` volume formatted with an older cluster ID | Run `docker compose ... down -v` (dev) or keep `KAFKA_CLUSTER_ID` unchanged across restarts |
| Port conflict (`3000`, `8181`, `80`, `443`) on host | Local dev server (`npm run dev` or standalone Docker Keycloak) already running | Stop conflicting process or set `FRONTEND_PORT` / `KEYCLOAK_PORT` before `docker compose up` |
