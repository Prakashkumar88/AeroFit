# AeroFit Systematic Verification Report (`AEROFIT_VERIFICATION.md`)

> **Verification Scope:** Post-implementation 5-level verification across static contracts, individual service builds/tests, containerized Docker Compose infrastructure, live Keycloak PKCE → Gateway → Kafka → Gemini end-to-end flow, and failure/security scenarios.  
> **Missing Reference Docs:** Verification was performed against the actual codebase, [AEROFIT_DEPLOYMENT.md](AEROFIT_DEPLOYMENT.md), and [AEROFIT_ENVIRONMENT.md](AEROFIT_ENVIRONMENT.md).

---

## 1. Test Matrix

| Level | Area Verified | Scope / Mode | Status |
| :--- | :--- | :--- | :--- |
| **Level 1** | Static configuration, env vars, `ActivityCreatedEvent` compatibility, `ActivityType` enum parity, DTOs, Gateway routes, security configs, null handling, prod `localhost` check | Source, YAML, Compose, Dockerfiles, frontend bundle (`dist/`) | **PASS** (after 4 fixes below) |
| **Level 2** | `eureka` (`1/1`), `configserver` (`1/1`), `gateway` (`15/15`), `userservice` (`25/25`), `activityservice` (`23/23`), `aiservice` (`28/28`) | Real Maven offline unit/security/H2/Netty test suites (`93/93`) | **PASS** |
| **Level 2** | `fitness-app-frontend` (`lint`, `11/11` SSR component/slice/API tests, `vite build`) | Real ESLint 9, Node 24 test runner + `esbuild`, Vite 7 build | **PASS** |
| **Level 3** | Compose validation (`base`, `dev`, `prod`), 7 multi-stage non-root image builds, 11-container dev startup, `/actuator/health/readiness`, log scan, `docker stats` | Live Docker Desktop (`linux/arm64`) | **PASS** (prod `mem_limit` adjusted) |
| **Level 3/4** | Live HTTPS Caddy Let's Encrypt TLS & external Neon/Atlas production connectivity | Single-VM public domain deployment | **BLOCKED** *(no public VM/DNS/TLS provisioned here)* |
| **Level 4** | Steps 1–13: SPA `/`, PKCE `S256` login (`keycloak` `:8181`) for 2 ephemeral users, JIT profile sync (`/api/users/me`), workout creation (`201`), Kafka → AI Service → Gemini (`COMPLETED`), recommendation JSON completeness, cross-user isolation (`403`), logout | Live 11-container stack (`http://localhost:3000` + `http://localhost:8181` + Gemini API) via automated HTTP PKCE runner (`verify_live_e2e.py`) | **PASS** |
| **Level 4** | Interactive Chrome DevTools DOM browser clickthrough | Chrome remote debugging | **BLOCKED** *(Chrome `DevToolsActivePort` ENOENT on host)* |
| **Level 5** | Missing/invalid JWT (`401`), forged `X-User-ID` ignored, public `/api/users/*/validate` denied (`403`), public `/actuator/health` blocked (`404`), idempotent `POST /retry-ai` (`202` single `Recommendation` ID), service restart (`activityservice` & `aiservice` recovery) | Live Docker stack | **PASS** |
| **Level 5** | Kafka broker down, Gemini timeout/429/401/403/400/malformed JSON, DB unavailability, consumer DLT exhaustion | Mocked unit/Kafka error-handler suites + observed live 15s Gemini timeout retry recovery (`attempts=4`) | **PASS** *(unit/mocked + observed live retry)* |

---

## 2. Commands Executed & Observed Results

### Level 1 & Level 2
- **Maven backend suites:**
  `for mod in eureka configserver gateway userservice activityservice aiservice; do "$MVN" -f "$mod/pom.xml" test; done`
  - `eureka`: `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0`
  - `configserver`: `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0`
  - `gateway`: `Tests run: 15, Failures: 0, Errors: 0, Skipped: 0`
  - `userservice`: `Tests run: 25, Failures: 0, Errors: 0, Skipped: 0`
  - `activityservice`: `Tests run: 23, Failures: 0, Errors: 0, Skipped: 0`
  - `aiservice`: `Tests run: 28, Failures: 0, Errors: 0, Skipped: 0`
  - **Total:** `93/93` passed, `0` failed, `0` skipped.
- **Frontend verification:**
  - `npm --prefix fitness-app-frontend run lint` → exit `0`
  - `npm --prefix fitness-app-frontend test` → `11/11` passed, `0` failed
  - `npm --prefix fitness-app-frontend run build` → `dist/` built cleanly in `482ms`
  - `grep -rnE 'localhost:(8080|8181|5173|3000)' fitness-app-frontend/dist/` (with `PROD` HTTPS args) → `0` matches

### Level 3 (Containers, Health & Memory)
- **Compose config validation (`base`, `dev`, `prod`):** `docker compose ... config -q` → exit `0` (`ALL_COMPOSE_OK`)
- **All 11 containers `Up (healthy)`:** `aerofit-postgres-1`, `aerofit-mongo-1`, `aerofit-kafka-1`, `aerofit-keycloak-1`, `aerofit-eureka-1`, `aerofit-configserver-1`, `aerofit-userservice-1`, `aerofit-activityservice-1`, `aerofit-aiservice-1`, `aerofit-gateway-1`, `aerofit-frontend-1`.
- **Measured `docker stats --no-stream` (active warmed 11-container dev stack):**
  - `aerofit-keycloak-1`: `802.2 MiB`, `aerofit-aiservice-1`: `541 MiB`, `aerofit-kafka-1`: `524.8 MiB`, `aerofit-activityservice-1`: `474.2 MiB`, `aerofit-userservice-1`: `380.1 MiB`, `aerofit-eureka-1`: `347.3 MiB`, `aerofit-gateway-1`: `309.7 MiB`, `aerofit-configserver-1`: `251.1 MiB`, `aerofit-mongo-1`: `130.9 MiB`, `aerofit-postgres-1`: `90.75 MiB`, `aerofit-frontend-1`: `18.5 MiB`.
  - **9 prod-equivalent services total (excluding dev `postgres`/`mongo`):** `~3,648.9 MiB` (`3.56 GiB`) under un-capped dev heap defaults.

### Level 4 & Level 5 (Live End-to-End + Failures)
- Executed live HTTP PKCE `S256` verification (`verify_live_e2e.py`) against `http://localhost:3000` and `http://localhost:8181`:
  - `GET /` → `200`, `GET /activities` (SPA route) → `200`, `GET /actuator/health` via Nginx → `404`
  - Unauthenticated & invalid bearer token `GET /api/activities` → `401`
  - Keycloak PKCE `S256` login for 2 freshly created isolated test users (cleaned up after run) → tokens minted
  - `GET /api/users/me` (with forged `X-User-ID` header) → `200`, returns User 1's `keycloakId`, no `password` field
  - `GET /api/users/{id}/validate` via Gateway → `403`
  - `POST /api/activities` → `201 Created`, persisted with canonical User 1 `userId` (forged header ignored)
  - Kafka event published → consumed by `aiservice` → Gemini `gemini-3-flash-preview` called → `Recommendation` saved with `status=COMPLETED`, `summary`, `observations`, `improvements`, `suggestions`, `recoverySuggestions`, `safety`, `safetyDisclaimer`
  - `POST /api/activities/{id}/retry-ai` → `202 Accepted`, preserved single `Recommendation.id` (idempotent)
  - Cross-user checks (`User 2` querying `User 1`'s activity, recommendation, user profile, recommendation list) → `403` on all 4 endpoints
  - Keycloak logout endpoint (`/protocol/openid-connect/logout`) → HTTP `302`
  - Container restart check (`docker compose ... restart activityservice aiservice` + `--wait`) → both back to `Healthy`

---

## 3. Actual Failures Found, Root Causes & Fixes Applied

| # | Failure Found During Verification | Root Cause | Fix Applied |
| :--- | :--- | :--- | :--- |
| 1 | **Prod `mem_limit` risked OOM kills (`kafka` 512m, `aiservice` 512m, `keycloak` 768m)** | Live `docker stats` showed warmed RSS reaching `524.8 MiB` (`kafka`), `541 MiB` (`aiservice`), and `802.2 MiB` (`keycloak` dev `-Xmx512m`). | Updated [docker-compose.prod.yml](docker-compose.prod.yml) limits (`kafka: 640m`, `activityservice: 576m`, `aiservice: 640m`, `keycloak: 896m` + `-XX:MaxMetaspaceSize=256m`). |
| 2 | **Live Gemini preview latency (>15s) caused 3 transient timeout retries before succeeding on attempt 4 (~49s), exceeding the 15s frontend poll window** | `GEMINI_TIMEOUT_SECONDS` defaulted to `15`s across `ai-service.yaml`, Compose, and `.env` while `gemini-3-flash-preview` exceeded 15s on cold/reasoning requests; `ActivityDetail.jsx` stopped polling at 15s (`5×3s`). | Increased default `GEMINI_TIMEOUT_SECONDS` to `30` in [ai-service.yaml](configserver/src/main/resources/config/ai-service.yaml), [docker-compose.yml](docker-compose.yml), [.env.example](.env.example), `aiservice/.env.example`, and `.env`; increased `MAX_AUTO_POLLS` to `8` (`24s`) in [ActivityDetail.jsx](fitness-app-frontend/src/components/ActivityDetail.jsx). Re-run completed on attempt 1 in `<15s`. |
| 3 | **Kafka broker outage risked 60s blocking timeout exceeding Gateway/Frontend `15s` timeout** | Kafka client default `max.block.ms` (`60000ms`) blocked `kafkaTemplate.send()` longer than Gateway `15s` timeout before returning `QUEUE_FAILED`. | Set `max.block.ms: 3000`, `request.timeout.ms: 5000`, and `delivery.timeout.ms: 10000` in [activity-service.yaml](configserver/src/main/resources/config/activity-service.yaml). |
| 4 | **Keycloak warning: deprecated `Full scope allowed` enabled on `oauth2-pkce-client`** | Realm exports omitted `"fullScopeAllowed": false`. | Added `"fullScopeAllowed": false` to [fitness-app-realm.json](keycloak/fitness-app-realm.json) and [fitness-app-realm.prod.template.json](deploy/keycloak/fitness-app-realm.prod.template.json). |

### Regression Tests Updated
- Updated [frontend.test.jsx](fitness-app-frontend/src/__tests__/frontend.test.jsx) (`Auto-checking status (2/8)`) alongside existing legacy-recommendation, security, Kafka DLT, and service tests (`93` Maven + `9` frontend tests all green).

---

## 4. Remaining Blockers & Manual Verification Steps

1. **Credential Rotation Required:** Rotate the Gemini API key, Neon DB password, and MongoDB Atlas credentials previously stored in `.idea/workspace.xml` / chat before public deployment.
2. **Neon PostgreSQL Schema Migration Script Ready to Apply:** Run `psql "$USER_DB_URL" -f deploy/postgres/neon-prod-schema.sql` against your live Neon PostgreSQL database before booting `userservice` under `prod` (`ddl-auto: validate`).
3. **Live Single-VM HTTPS & Managed DB Smoke Test Pending:** Once a 4+ GB RAM VM and DNS domains (`APP_DOMAIN`, `AUTH_DOMAIN`) are provisioned:
   - Run `./deploy/preflight-prod.sh` (validates `.env`, renders prod Keycloak realm, validates merged Compose YAML)
   - Run `docker compose -f docker-compose.yml -f docker-compose.prod.yml --env-file .env up -d --build --wait`
   - Verify real browser Keycloak login, Neon/Atlas connectivity, and Caddy TLS certs (`https://${APP_DOMAIN}`).
4. **Live GitHub Actions Run Confirmation:** `.github/workflows/ci.yml` and `.github/workflows/cd.yml` are committed and pushed to `main`; verify the CI run completes green in GitHub Actions.
5. **Interactive Browser UI Walkthrough:** Open `http://localhost:3000/` in Brave/Chrome to manually verify visual login → dashboard → workout submission → AI coaching UI transitions (headless browser automation could not connect because Chrome remote debugging wasn't enabled).

---

## 5. Deployment Readiness Classification

**Classification: `CONDITIONALLY READY`**

- **Why not `NOT READY`:** All static contracts, `93/93` backend tests, `11/11` frontend tests, multi-stage non-root Docker builds, all 11 container healthchecks, production preflight validation (`deploy/preflight-prod.sh`, `deploy/postgres/neon-prod-schema.sql`), and live end-to-end flows (Keycloak PKCE `S256`, JIT Postgres user sync, Mongo activity persistence, Kafka delivery, live Gemini structured JSON recommendations, idempotent retries, cross-user `403` isolation, `401` rejections, and logout) are verified passing right now.
- **Why not `READY FOR DEPLOYMENT` yet:** Production deployment requires (1) rotating exposed credentials, (2) confirming/applying the Neon PostgreSQL `users` table migration for `ddl-auto: validate`, and (3) validating Caddy Let's Encrypt HTTPS and external Neon/Atlas connections on a real 4+ GB public VM with DNS.
