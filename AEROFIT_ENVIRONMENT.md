# AeroFit Environment & Production Configuration Reference (`AEROFIT_ENVIRONMENT.md`)

> **Security Rule:** `.env` files are plain text and do **not** provide encryption. Never commit `.env` files or real credentials to Git. Restrict host `.env` file permissions (`chmod 600 .env`) and inject production secrets via your host/CI secret manager.

---

## 1. Environment Separation Model

AeroFit separates runtime configuration across three explicit modes:

1. **Local IDE Development (`default` Spring profile + host Vite dev server):**
   - Backend services import `optional:configserver:${CONFIG_SERVER_URL:http://localhost:8888}` and use `localhost` defaults (`localhost:8181`, `localhost:9092`, `localhost:8761`) plus service-level `.env` templates (`gateway/.env.example`, `userservice/.env.example`, `activityservice/.env.example`, `aiservice/.env.example`, `fitness-app-frontend/.env.example`).
   - Keycloak uses [keycloak/fitness-app-realm.json](keycloak/fitness-app-realm.json) (`http://localhost:5173/*` and `http://localhost:3000/*`).
2. **Docker Compose Development ([docker-compose.yml](docker-compose.yml) + [docker-compose.dev.yml](docker-compose.dev.yml)):**
   - Spins up local `postgres:17-alpine` and `mongo:8.0` inside `aerofit-net` alongside `kafka:4.3.1` (KRaft) and `keycloak:26.8.4` (`start-dev --import-realm`).
   - Internal container-to-container communication uses Docker DNS (`configserver`, `eureka`, `kafka`, `keycloak`, `postgres`, `mongo`), while only `127.0.0.1:3000` (Nginx SPA + `/api/` proxy) and `127.0.0.1:8181` (Keycloak) are published on localhost.
3. **Single-VM HTTPS Production ([docker-compose.yml](docker-compose.yml) + [docker-compose.prod.yml](docker-compose.prod.yml)):**
   - Activates `SPRING_PROFILES_ACTIVE=prod` across `gateway`, `userservice`, `activityservice`, and `aiservice`.
   - `application.yaml` switches Config Server import from `optional:` to mandatory (`configserver:${CONFIG_SERVER_URL}`).
   - Config Server `prod` profile sections drop **all** `localhost` defaults for `EUREKA_URI`, `KEYCLOAK_ISSUER_URI`, `KEYCLOAK_JWK_SET_URI`, `CORS_ALLOWED_ORIGINS`, `KAFKA_BOOTSTRAP_SERVERS`, `INTERNAL_SERVICE_SECRET`, and `GEMINI_KEY` so missing production values fail fast at startup.
   - Caddy (`caddy:2.9-alpine` via [deploy/caddy/Caddyfile](deploy/caddy/Caddyfile)) terminates real Let's Encrypt TLS on ports `80`/`443`, blocks `/actuator*` (`404`) and Keycloak `/admin*` (`403`), and forwards `X-Forwarded-Proto`/`Host` headers (`KC_PROXY_HEADERS=xforwarded`).
   - Keycloak imports a domain-specific realm generated from [deploy/keycloak/fitness-app-realm.prod.template.json](deploy/keycloak/fitness-app-realm.prod.template.json) via [deploy/keycloak/render-prod-realm.sh](deploy/keycloak/render-prod-realm.sh) with zero `localhost` redirect URIs.

---

## 2. Environment Variable Inventory

| Variable Name | Required Service(s) | Development Example (Placeholders Only) | Production Purpose | Secret? | Validation Requirements |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `APP_DOMAIN` | `caddy`, `gateway`, `frontend` build, Keycloak realm render | `aerofit.example.com` (unused in local dev) | Primary HTTPS domain for Caddy TLS, CORS allowed origin, Vite redirect URI, and Keycloak client `redirectUris`/`webOrigins` | No | Required in prod (`${APP_DOMAIN:?}`); valid public DNS hostname (no `localhost` or scheme prefix) |
| `AUTH_DOMAIN` | `caddy`, `keycloak`, `gateway`, `userservice`, `activityservice`, `aiservice`, `frontend` build | `auth.aerofit.example.com` (unused in local dev) | Public HTTPS domain for Keycloak (`KC_HOSTNAME`, JWT `iss`, and `VITE_KEYCLOAK_URL`) | No | Required in prod (`${AUTH_DOMAIN:?}`); valid public DNS hostname resolving to VM; must match `KEYCLOAK_ISSUER_URI` host |
| `FRONTEND_PORT` | `docker-compose.dev.yml` | `3000` | Localhost-only host port for Nginx container in dev (unused in prod) | No | Valid TCP port (`1024–65535`); omitted in prod where Caddy owns `80`/`443` |
| `KEYCLOAK_PORT` | `docker-compose.dev.yml` | `8181` | Localhost-only host port for Keycloak HTTP in dev (unused in prod) | No | Valid TCP port; omitted in prod |
| `VITE_API_BASE_URL` | `fitness-app-frontend` (build-time) | `/api` (Docker Nginx) or `http://localhost:8080/api` (Vite dev) | API base path baked into React bundle (`dist/`) | No | `/api` recommended in Docker/prod so Nginx/Caddy proxy avoids cross-origin calls; production builds default to `/api` (never `localhost`) |
| `VITE_KEYCLOAK_URL` | `fitness-app-frontend` (build-time) | `http://localhost:8181` | Keycloak base URL used by browser OIDC PKCE redirects | No | Must be `https://${AUTH_DOMAIN}` in production builds; must not be empty or `localhost` in prod |
| `VITE_KEYCLOAK_REALM` | `fitness-app-frontend` (build-time) | `fitness-app` | Keycloak realm name in OIDC endpoints | No | Must match `KEYCLOAK_REALM` (`fitness-app`) |
| `VITE_KEYCLOAK_CLIENT_ID` | `fitness-app-frontend` (build-time) | `oauth2-pkce-client` | Public PKCE OIDC client ID | No | Must match `KEYCLOAK_CLIENT_ID` and imported realm client |
| `VITE_REDIRECT_URI` | `fitness-app-frontend` (build-time) | `http://localhost:3000/` (Docker) or `http://localhost:5173/` (Vite) | OIDC login & RP-initiated logout redirect URI | No | Must be `https://${APP_DOMAIN}/` in prod and match Keycloak client `redirectUris` |
| `CONFIG_SERVER_URL` | `gateway`, `userservice`, `activityservice`, `aiservice` | `http://configserver:8888` | Spring Cloud Config Server base URL | No | Mandatory (non-`optional`) in `prod` profile; container DNS in Docker |
| `CONFIG_SERVER_PORT` | `configserver` | `8888` | HTTP listening port inside container | No | Valid port (`8888`); internal `aerofit-net` only |
| `EUREKA_PORT` | `eureka` | `8761` | HTTP listening port inside container | No | Valid port (`8761`); internal `aerofit-net` only |
| `EUREKA_URI` | `gateway`, `userservice`, `activityservice`, `aiservice` | `http://eureka:8761/eureka` | Service registry URL | No | Required in `prod` profile (no `localhost` fallback); container DNS |
| `EUREKA_PREFER_IP` | `gateway`, `userservice`, `activityservice`, `aiservice` | `true` | Registers container IPv4 instead of Docker container ID | No | Boolean `true` recommended in Docker |
| `GATEWAY_PORT` | `gateway` | `8080` | Netty HTTP port inside container | No | Valid port (`8080`); internal `aerofit-net` only in prod |
| `GATEWAY_CONNECT_TIMEOUT_MS` | `gateway` | `5000` | Outbound HTTP client connect timeout (ms) | No | Positive integer (`1000–15000`) |
| `GATEWAY_RESPONSE_TIMEOUT` | `gateway` | `15s` | Outbound HTTP response timeout | No | Spring Duration string (e.g. `15s`) |
| `USER_SERVICE_URI` | `gateway` | `lb://USER-SERVICE` | Route target URI for `/api/users/**` | No | Valid `lb://` or `http://` internal URI |
| `ACTIVITY_SERVICE_URI` | `gateway` | `lb://ACTIVITY-SERVICE` | Route target URI for `/api/activities/**` | No | Valid `lb://` or `http://` internal URI |
| `AI_SERVICE_URI` | `gateway` | `lb://AI-SERVICE` | Route target URI for `/api/recommendations/**` | No | Valid `lb://` or `http://` internal URI |
| `USER_SERVICE_BASE_URL` | `gateway` | `http://USER-SERVICE` | `UserService` WebClient base URL | No | Valid `http://USER-SERVICE` or internal DNS URL |
| `KEYCLOAK_REALM` | `keycloak`, Compose interpolation | `fitness-app` | Realm identifier | No | Non-empty realm name matching JSON import |
| `KEYCLOAK_ADMIN` | `keycloak` | `replace-with-keycloak-admin` | Initial Keycloak bootstrap admin username | **Yes** | Non-empty on initial realm/DB bootstrap |
| `KEYCLOAK_ADMIN_PASSWORD` | `keycloak` | `replace-with-keycloak-admin-password` | Initial Keycloak bootstrap admin password | **Yes** | Strong random password; never commit |
| `KEYCLOAK_ISSUER_URI` | `gateway`, `userservice`, `activityservice`, `aiservice` | `http://localhost:8181/realms/fitness-app` | Exact JWT `iss` claim validated on every API request | No | Required in `prod` (`https://${AUTH_DOMAIN}/realms/fitness-app`); must match public Keycloak URL |
| `KEYCLOAK_JWK_SET_URI` | `gateway`, `userservice`, `activityservice`, `aiservice` | `http://keycloak:8080/realms/fitness-app/protocol/openid-connect/certs` | Internal JWKS signing key fetch URL | No | Required in `prod`; uses internal Docker DNS `keycloak:8080` so token validation stays off public internet |
| `KEYCLOAK_CLIENT_ID` | `gateway`, `userservice`, `activityservice`, `aiservice` | `oauth2-pkce-client` | Allowed `azp` (authorized party) JWT claim | No | Must match public PKCE client ID |
| `KEYCLOAK_ALLOWED_AUDIENCES` | `gateway`, `userservice`, `activityservice`, `aiservice` | `oauth2-pkce-client` | Allowed `aud` claim list in JWTs | No | Must include `oauth2-pkce-client` (injected via realm audience mapper) |
| `CORS_ALLOWED_ORIGINS` | `gateway` | `http://localhost:3000,http://localhost:5173` | Explicit origins permitted by Gateway CORS | No | Required in `prod` (`https://${APP_DOMAIN}`); wildcard `*` is filtered/rejected |
| `INTERNAL_SERVICE_SECRET` | `gateway`, `userservice`, `activityservice` | `replace-with-strong-random-secret` | Shared `X-Internal-Service-Token` authenticating internal S2S calls | **Yes** | Required in `prod` (`openssl rand -hex 32`); must match across all 3 services; Gateway strips inbound client copies |
| `REQUIRE_INTERNAL_TOKEN` | `userservice` | `false` (dev) / `true` (prod) | Enforces `X-Internal-Service-Token` on `/api/users/*/validate` | No | Forced `true` in `prod` profile |
| `USER_SERVICE_PORT` | `userservice` | `8081` | Tomcat port inside container | No | Valid port (`8081`); internal only |
| `USER_DB_URL` | `userservice` | `jdbc:postgresql://postgres:5432/neondb` | PostgreSQL JDBC connection URL (Neon TLS in prod) | **Yes** *(if host/params sensitive)* | Required (`${USER_DB_URL:?}` in prod); Neon requires `?sslmode=require` |
| `USER_DB_USERNAME` | `userservice` | `replace-with-db-username` | PostgreSQL username | **Yes** | Required (`${USER_DB_USERNAME:?}` in prod) |
| `USER_DB_PASSWORD` | `userservice` | `replace-with-db-password` | PostgreSQL password | **Yes** | Required (`${USER_DB_PASSWORD:?}` in prod); rotate if ever exposed |
| `USER_DB_MAX_POOL_SIZE` | `userservice` | `5` | HikariCP max connections (tuned for Neon free tier) | No | Positive integer (`3–10` for free tier) |
| `USER_DB_MIN_IDLE` | `userservice` | `1` | HikariCP minimum idle connections | No | Non-negative integer `<= USER_DB_MAX_POOL_SIZE` |
| `USER_JPA_DDL_AUTO` | `userservice` | `update` (dev) / `validate` (prod) | Hibernate schema mode | No | Must be `validate` in prod |
| `USER_JPA_SHOW_SQL` | `userservice` | `false` | SQL statement logging toggle | No | Keep `false` in prod (log hygiene) |
| `LOCAL_PG_USER` / `LOCAL_PG_PASSWORD` | `docker-compose.dev.yml` (`postgres`) | `aerofit` / `aerofit_dev_only` | Local dev-only PostgreSQL container credentials | Dev-only | Never used by `docker-compose.prod.yml` |
| `ACTIVITY_SERVICE_PORT` | `activityservice` | `8082` | Tomcat port inside container | No | Valid port (`8082`); internal only |
| `ACTIVITY_MONGODB_URI` | `activityservice` | `mongodb://mongo:27017/fitnessMicroDB` | MongoDB URI (MongoDB Atlas `mongodb+srv://...` in prod) | **Yes** *(contains DB credentials in Atlas URI)* | Required (`${ACTIVITY_MONGODB_URI:?}` in prod) |
| `ACTIVITY_MONGODB_DB` | `activityservice` | `fitnessMicroDB` | MongoDB database name | No | Non-empty DB name |
| `ACTIVITY_MONGO_AUTO_INDEX` | `activityservice` | `true` | Creates Mongo compound indexes on startup | No | Boolean `true`/`false` |
| `AI_SERVICE_PORT` | `aiservice` | `8083` | Tomcat port inside container | No | Valid port (`8083`); internal only |
| `AI_MONGODB_URI` | `aiservice` | `mongodb://mongo:27017/aiRecommendations` | MongoDB URI (MongoDB Atlas `mongodb+srv://...` in prod) | **Yes** *(contains DB credentials in Atlas URI)* | Required (`${AI_MONGODB_URI:?}` in prod) |
| `AI_MONGODB_DB` | `aiservice` | `aiRecommendations` | MongoDB database name | No | Non-empty DB name |
| `AI_MONGO_AUTO_INDEX` | `aiservice` | `true` | Creates unique `activityId` and compound indexes | No | Keep `true` (ensures recommendation idempotency index) |
| `GEMINI_BASE_URL` | `aiservice` | `https://generativelanguage.googleapis.com/v1beta` | Gemini API base URL | No | HTTPS URL |
| `GEMINI_MODEL` | `aiservice` | `gemini-3-flash-preview` | Gemini model ID | No | Valid supported Gemini model name |
| `GEMINI_URL` | `aiservice` | *(empty)* | Optional full endpoint override | No | Leave empty unless overriding `GEMINI_BASE_URL` + `GEMINI_MODEL` |
| `GEMINI_KEY` | `aiservice` | `replace-with-gemini-api-key` | Google Gemini API key (server-side only) | **Yes** | Required (`${GEMINI_KEY:?}` in prod); never expose in frontend/logs |
| `GEMINI_CONNECT_TIMEOUT_MS` | `aiservice` | `5000` | HTTP connect timeout to Gemini | No | Positive integer (ms) |
| `GEMINI_TIMEOUT_SECONDS` | `aiservice` | `15` | HTTP response timeout to Gemini | No | Positive integer (seconds) |
| `GEMINI_TEMPERATURE` | `aiservice` | `0.4` | Gemini sampling temperature | No | Float `0.0–1.0` |
| `GEMINI_MAX_OUTPUT_TOKENS` | `aiservice` | `4096` | Max tokens in structured JSON output | No | Positive integer (`1024–8192`; `4096` avoids reasoning-model truncation) |
| `KAFKA_BOOTSTRAP_SERVERS` | `activityservice`, `aiservice` | `kafka:9092` | Kafka broker bootstrap address | No | Required in `prod` (`kafka:9092`, internal DNS only) |
| `KAFKA_ACTIVITY_TOPIC` | `activityservice`, `aiservice` | `activity-events` | Activity-created Kafka topic (DLT uses `<topic>.DLT`) | No | Non-empty valid Kafka topic name |
| `KAFKA_PRODUCER_ACKS` | `activityservice` | `all` | Kafka producer durability acknowledgment mode | No | `all`, `1`, or `0` |
| `KAFKA_CLUSTER_ID` | `kafka` | `MkU3OEVBNTcwNTJENDM2Qk` | KRaft 22-char base64 UUID cluster identifier | No | Immutable once `kafka_data` volume is formatted |
| `AI_KAFKA_GROUP_ID` | `aiservice` | `activity-processor-group` | Kafka consumer group ID | No | Non-empty consumer group name |
| `AI_KAFKA_RETRY_INTERVAL_MS` | `aiservice` | `2000` | Backoff delay before DLT retry (ms) | No | Positive integer |
| `AI_KAFKA_RETRY_MAX_ATTEMPTS` | `aiservice` | `2` | Number of consumer retries after initial failure | No | Non-negative integer |
| `KAFKA_HEAP_OPTS` / `KEYCLOAK_JAVA_OPTS` / `SERVICE_JAVA_OPTS` / `EUREKA_JAVA_OPTS` / `CONFIG_JAVA_OPTS` | Infrastructure & Java containers | `-Xmx384m -Xms256m` / `-XX:MaxRAMPercentage=75.0` | JVM memory sizing flags inside containers | No | Avoid arbitrary fixed low `-Xmx` that fails container startup |

---

## 3. Keycloak Issuer vs. Internal Routing Design

In HTTPS production behind Caddy (`Caddyfile`), two different paths must agree without weakening JWT validation:

1. **Browser → Public HTTPS Keycloak (`https://${AUTH_DOMAIN}`):**
   - Frontend PKCE redirects the browser to `https://${AUTH_DOMAIN}/realms/fitness-app/protocol/openid-connect/auth`.
   - Keycloak runs with `KC_HOSTNAME=https://${AUTH_DOMAIN}`, `KC_HOSTNAME_STRICT=true`, and `KC_PROXY_HEADERS=xforwarded` behind Caddy TLS termination, so every minted access token contains `"iss": "https://<AUTH_DOMAIN>/realms/fitness-app"`.
2. **Backend Containers → Internal Docker DNS (`http://keycloak:8080`):**
   - `gateway`, `userservice`, `activityservice`, and `aiservice` fetch JWKS public signing keys over `aerofit-net` via `KEYCLOAK_JWK_SET_URI=http://keycloak:8080/realms/fitness-app/protocol/openid-connect/certs` (avoiding public hairpin DNS/TLS overhead).
   - Simultaneously, every service keeps full `JwtValidators.createDefaultWithIssuer(KEYCLOAK_ISSUER_URI)` + signature + expiration + `aud`/`azp` validation enabled against `KEYCLOAK_ISSUER_URI=https://${AUTH_DOMAIN}/realms/fitness-app`.

---

## 4. Secret Hygiene & Git History Remediation Note

- **Ignored Secrets:** `.env`, `.env.*` (except `.env.example`), `.idea/`, `**/.idea/`, `keycloak/prod-import/`, `target/`, `node_modules/`, and `dist/` are excluded via [.gitignore](.gitignore) and `.dockerignore` files.
- **Local IDE Workspace Files Found During Audit:** `.idea/workspace.xml` (on this machine, ignored by `.gitignore`) still contains an earlier local `GEMINI_KEY` run configuration entry, and `.idea/dataSources.xml` contains Neon/Atlas hostnames.
- **Workspace Status:** No `.git/` directory currently exists in this folder. **If this project is pushed to Git or already exists in another Git repository where real Neon, MongoDB Atlas, or Gemini credentials were ever committed**, deleting them from the latest commit is **not sufficient**:
  1. **Immediately rotate** the Neon DB password, MongoDB Atlas user credentials, and Gemini API key.
  2. Clean historical commits before making any repository public using `git filter-repo` (never rewritten automatically by tooling).
