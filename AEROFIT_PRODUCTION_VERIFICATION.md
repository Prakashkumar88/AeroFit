# AeroFit Production Debugging & Verification Report (`AEROFIT_PRODUCTION_VERIFICATION.md`)

> **Role & Scope:** Production debugging audit across runtime logs, service discovery, Gateway routing, Kafka/Gemini integration, Keycloak `start` (production) mode, and Spring `prod` profiles in the local Docker Compose environment.  
> **Public Cloud Status:** **Not yet deployed to a public cloud VM** (Step 1 blocked awaiting user cloud console verification / CLI auth and domain DNS; all runtime reproductions and fixes below were verified against the live 11-container Docker stack and isolated `kc-prod-probe` / `prod`-profile runs without weakening TLS, JWT validation, CORS, or firewall boundaries).

---

## 1. Confirmed Issues Reproduced, Fixed & Verified

### Issue 1: Gateway HTTP `500` (`Connection refused`) & `503` After Service Container Restart
- **Symptom:**
  - Right after `aiservice` restarted, `GET /api/recommendations/activity/...` returned HTTP `500`: `io.netty.channel.AbstractChannel$AnnotatedConnectException: Connection refused (connect failed): /172.19.0.9:8083`.
  - During simultaneous restart of `userservice` and `gateway`, `GET /api/users/me` returned HTTP `503` (`No servers available for service: USER-SERVICE`) 9 seconds after `userservice` registered.
- **Confirmed Root Cause:**
  1. Eureka Server (`eureka`) defaulted `response-cache-update-interval-ms` to **`30000ms`** (`30s`) and `eviction-interval-timer-in-ms` to `60000ms` (`60s`), so newly registered container IPs were invisible (`Registered Applications size is zero : true` in `gateway-1` at `12:49:04`) even after `userservice-1` registered at `12:49:00`.
  2. Eureka Client & Spring Cloud LoadBalancer defaulted to `registry-fetch-interval-seconds: 30`, `lease-renewal-interval-in-seconds: 30`, `lease-expiration-duration-in-seconds: 90`, and `loadbalancer.cache.ttl: 35s`.
  3. Gateway had no idempotent `GET` retry policy when hitting a stale LoadBalancer IP during container rolling restarts.
- **Evidence (Container Logs):**
  - `userservice-1`: `12:49:00.917Z ... registration status: 204`
  - `gateway-1`: `12:49:04.886Z ... Registered Applications size is zero : true`
  - `gateway-1`: `12:49:09.106Z ... RoundRobinLoadBalancer : No servers available for service: USER-SERVICE`
  - Earlier `gateway-1` log (`12:36:07.657Z`): `500 Server Error ... Connection refused: /172.19.0.9:8083`
- **Affected Components:** Service Discovery (`eureka`), API Gateway (`gateway-service.yaml`), Business Services (`user-service.yaml`, `activity-service.yaml`, `ai-service.yaml`).
- **Fix Applied:**
  - Configured fast discovery/eviction on [eureka/application.yaml](eureka/src/main/resources/application.yaml): `response-cache-update-interval-ms: 5000`, `eviction-interval-timer-in-ms: 10000`.
  - Configured 5s registry fetch + 10s lease renewal / 30s expiration + `spring.cloud.loadbalancer.cache.ttl: 5s` across [gateway-service.yaml](configserver/src/main/resources/config/gateway-service.yaml), [user-service.yaml](configserver/src/main/resources/config/user-service.yaml), [activity-service.yaml](configserver/src/main/resources/config/activity-service.yaml), and [ai-service.yaml](configserver/src/main/resources/config/ai-service.yaml).
  - Added bounded `Retry` filter restricted strictly to idempotent `GET` requests on `IOException` / `502` / `503` in [gateway-service.yaml](configserver/src/main/resources/config/gateway-service.yaml).
- **Commands Executed & Verification Result:**
  - `mvn -q -f eureka/pom.xml test`, `mvn -q -f configserver/pom.xml test`, `mvn -q -f gateway/pom.xml test` → all passed (`0` failures).
  - Rebuilt `eureka` & `configserver`, restarted `userservice`, `activityservice`, `aiservice`, `gateway`, and immediately ran `verify_live_e2e.py` right after healthchecks cleared (`7.6s`) → **PASS** (`0` `500`/`503` errors across `/api/users/me`, `/api/activities`, `/api/recommendations`).
- **Remaining Risk:** A ~5-second window still exists immediately after a container restart before Eureka Server refreshes its read-only cache (`POST` requests intentionally do not auto-retry at Gateway to prevent duplicate side effects).

---

### Issue 2: Gemini Reasoning Model Truncated JSON (`Unexpected end-of-input`) Under `1024` Token Cap
- **Symptom:** On live activity `6b34fb3493443f984082a352`, Gemini returned incomplete JSON, failing processing as `Permanent AI failure: Gemini response contained malformed JSON`.
- **Confirmed Root Cause:** `gemini.api.max-output-tokens` defaulted to **`1024`**. On `gemini-3-flash-preview` (a reasoning model whose `maxOutputTokens` cap shares thinking + structured JSON output), `1024` tokens truncated multi-field JSON mid-string (`finishReason: "MAX_TOKENS"`), and `ActivityAIService` did not report `MAX_TOKENS` explicitly.
- **Evidence (Container Logs):**
  - `aiservice-1` (`12:38:18.044Z`): `Malformed Gemini JSON for activity 6b34fb3493443f984082a352 ... Unexpected end-of-input: was expecting closing quote for a string value`
- **Affected Components:** AI Service (`ActivityAIService.java`), Config (`ai-service.yaml`), Compose/Env templates.
- **Fix Applied:**
  - Raised default `GEMINI_MAX_OUTPUT_TOKENS` from `1024` to `4096` across [ai-service.yaml](configserver/src/main/resources/config/ai-service.yaml), [docker-compose.yml](docker-compose.yml), [.env.example](.env.example), `aiservice/.env.example`, `.env`, and [AEROFIT_ENVIRONMENT.md](AEROFIT_ENVIRONMENT.md).
  - Updated [ActivityAIService.java](aiservice/src/main/java/com/fitness/aiservice/service/ActivityAIService.java#L120-L125) to surface `"MAX_TOKENS"` explicitly when truncated, and added a regression unit test in [ActivityAIServiceTests.java](aiservice/src/test/java/com/fitness/aiservice/ActivityAIServiceTests.java).
- **Commands Executed & Verification Result:**
  - `mvn -q -f aiservice/pom.xml test` (`28/28` + new `MAX_TOKENS` assertion inside test suite passed).
  - Live `verify_live_e2e.py` after container rebuild → `COMPLETED` recommendation persisted cleanly with structured `summary`, `observations`, `improvements`, `suggestions`, `recoverySuggestions`, `safety`, and `safetyDisclaimer`.
- **Remaining Risk:** Exceedingly verbose responses >4096 tokens or quota exhaustion (`429`) on Free Tier can still trigger `FAILED` status (`RecommendationStatus.FAILED`), cleanly recoverable via **Retry AI Analysis**.

---

## 2. Production-Mode Configuration Probes (Verified Clean)

### Probe A: Keycloak 26 `start` (Production Mode) Internal JWKS & Public HTTPS Issuer
- **Hypothesis Tested:** With `KC_HOSTNAME=https://auth.aerofit.example.com`, `KC_HOSTNAME_STRICT=true`, `KC_HTTP_ENABLED=true`, and `KC_PROXY_HEADERS=xforwarded` in `start` mode, does Keycloak serve `/realms/<realm>/protocol/openid-connect/certs` over internal container DNS (`Host: keycloak:8080`) without redirecting or rejecting the request?
- **Command Executed:** Booted temporary `quay.io/keycloak/keycloak:26.8.4 start` container (`kc-prod-probe`, removed cleanly afterward) and requested `/realms/master/protocol/openid-connect/certs` and `/realms/master/.well-known/openid-configuration` with `Host: keycloak:8080`.
- **Observed Result:** **PASS** — JWKS returned `HTTP/1.1 200 OK` JSON (`2917` bytes) while discovery advertised `"issuer":"https://auth.aerofit.example.com/realms/master"`.

### Probe B: Spring Boot `prod` Profile Fail-Fast Behavior
- **Command Executed:** `SPRING_PROFILES_ACTIVE=prod CONFIG_SERVER_URL=http://127.0.0.1:8888 mvn -f gateway/pom.xml spring-boot:run` (with Config Server unreachable on `8888`) plus live container check `curl http://configserver:8888/gateway-service/prod`.
- **Observed Result:** **PASS** — When Config Server is unreachable under `prod`, `gateway` fails fast with `ConfigClientFailFastException` rather than falling back to `localhost` defaults; when Config Server is reachable, `/gateway-service/prod` returns `HTTP 200`.

---

## 3. Public Cloud Deployment Status

- **Actual Public URLs:** *None live yet* — awaiting user confirmation of verified cloud account eligibility (Step 1 in [AEROFIT_CLOUD_PLAN.md](AEROFIT_CLOUD_PLAN.md)) and DNS hostnames (`APP_DOMAIN`, `AUTH_DOMAIN`).
- **Local Verified Endpoints (Currently Running Docker Dev Stack):**
  - Frontend SPA + Nginx API proxy: `http://localhost:3000/`
  - Keycloak OIDC (`fitness-app` realm): `http://localhost:8181/`
- **Rollback Readiness:** Once deployed via [.github/workflows/cd.yml](.github/workflows/cd.yml), roll back via `workflow_dispatch` (`action=rollback-to-tag`, `image_tag=<previous_sha>`).
