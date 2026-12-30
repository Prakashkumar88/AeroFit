# AeroFit GitHub Actions CI/CD Guide (`AEROFIT_CICD.md`)

> **Scope:** GitHub Actions CI ([.github/workflows/ci.yml](.github/workflows/ci.yml)) and manual single-VM SSH CD ([.github/workflows/cd.yml](.github/workflows/cd.yml)) designed for a solo portfolio repository using zero paid runners or external CI SaaS.

---

## 1. Workflow Architecture & Trade-Offs

AeroFit has **no root `pom.xml`** — it consists of six independent Maven modules (`eureka`, `configserver`, `gateway`, `userservice`, `activityservice`, `aiservice`) plus one Node/Vite frontend (`fitness-app-frontend`) and Docker Compose configs.

### Design Choice: Change-Aware Single CI Workflow + Matrix + Separate Manual CD

| Option | Pros | Cons | Verdict |
| :--- | :--- | :--- | :--- |
| **1. Static matrix on every push** | Simple YAML | Wastes CI minutes building all 6 JVMs + Docker images on docs/README edits | Rejected |
| **2. 7 separate per-service workflows** | Isolated status checks | Duplicates Java/Node setup & Compose validation 7 times; hard to enforce cross-service checks (`configserver`, `docker-compose*`) | Rejected |
| **3. Change-aware CI workflow + matrix + manual CD** | Skips expensive builds on pure `*.md` changes; runs only affected modules while keeping security-critical tests mandatory; single `CI Gate` check | Requires ~40 lines of path-detection logic in `detect-changes` | **Chosen** |

### Why Security-Critical Tests Stay Mandatory
Whenever **any** Java service or shared config (`configserver/`, `docker-compose*`, `deploy/`, `keycloak/`, `ci.yml`) changes, `detect-changes` automatically includes all four security-sensitive services (`gateway`, `userservice`, `activityservice`, `aiservice`) in `backend-test` so JWT, ownership, and trust-boundary regressions cannot slip through partial diffs.

---

## 2. CI Workflow Triggers & Jobs (`.github/workflows/ci.yml`)

### Triggers
- `pull_request` targeting `main`
- `push` to `main`
- `workflow_dispatch` (runs full matrix regardless of diff)

### Test Classification (Clear Distinction)

| Test Category | CI Job | Dependencies Used | Requires Secrets / External DBs / Gemini? |
| :--- | :--- | :--- | :--- |
| **Offline Unit, Security & Web Tests** | `backend-test` (`mvn -B test` per module) | H2 (`userservice`), MockMvc/WebTestClient, mocked Mongo/Kafka/Gemini (`WebClient`), ephemeral RSA JWTs | **No** |
| **Live Kafka Broker Integration Test** | `kafka-integration` (`mvn -B test -Dtest=KafkaBrokerIntegrationIT` in `aiservice`) | Ephemeral `apache/kafka:4.3.1` KRaft GitHub Actions service container on `localhost:9092` | **No** |
| **Frontend Lint, Component Tests & Build** | `frontend-test` (`npm ci`, `npm run lint`, `npm test`, `npm run build`) | Node `24` + `esbuild` + `react-dom/server` (`9` tests) + Vite with placeholder HTTPS `VITE_*` vars | **No** |
| **Container & Config Verification** | `docker-verify` | `docker compose config -q` (base/dev/prod), `./deploy/keycloak/render-prod-realm.sh`, `docker compose ... build` | **No** (dummy placeholders only) |
| **Full Browser/Managed DB E2E** | Run manually / on staging host | Keycloak + Postgres + Mongo + Kafka + Gemini API | External test creds (never in PR CI) |

### Build Matrix & Exact Commands

| Job | Runner & Setup | Commands |
| :--- | :--- | :--- |
| `detect-changes` | `ubuntu-latest` (`actions/checkout@v4`, `fetch-depth: 0`) | `git diff --name-only` (skips all heavy jobs on `.md`/`.idea`/`.vscode`-only edits) |
| `backend-test` | `ubuntu-latest`, Temurin Java `21` (`cache: maven`) | `chmod +x mvnw && ./mvnw -B test` inside each matrix `module` |
| `kafka-integration` | `ubuntu-latest`, Temurin Java `21`, `apache/kafka:4.3.1` service (`9092`) | `chmod +x mvnw && ./mvnw -B test -Dtest=KafkaBrokerIntegrationIT` (`aiservice`) |
| `frontend-test` | `ubuntu-latest`, Node `24` (`cache: npm` via `fitness-app-frontend/package-lock.json`) | `npm ci`, `npm run lint`, `npm test`, `npm run build`, `grep -rnE 'localhost:(8080\|8181\|5173\|3000)' dist/` |
| `docker-verify` | `ubuntu-latest`, Docker Buildx | `docker compose config -q` (`base`, `dev`, `prod`), `./deploy/keycloak/render-prod-realm.sh`, `docker compose -f docker-compose.yml -f docker-compose.dev.yml build` |
| `ci-summary` | `ubuntu-latest` (`if: always()`) | Fails the workflow if any executed upstream job fails or errors |

---

## 3. Manual CD Workflow (`.github/workflows/cd.yml`)

Automatic production deployment is intentionally **disabled** until the target VM and SSH host key are provisioned. `.github/workflows/cd.yml` runs strictly on **`workflow_dispatch`** from the `main` branch (`environment: production`).

### Deployment Flow
1. **`guard`:** Enforces `github.ref == 'refs/heads/main'` and validates `action` (`build-and-deploy` vs `rollback-to-tag`) + `image_tag`.
2. **`build-and-push` (`action=build-and-deploy`):** Builds all 7 container images and pushes immutable `ghcr.io/<owner>/aerofit-<service>:<github.sha>` tags to GitHub Container Registry using `GITHUB_TOKEN`.
3. **`deploy-vm`:**
   - Verifies required SSH secrets without printing values.
   - Configures `~/.ssh/known_hosts` with `secrets.DEPLOY_HOST_KEY` and enforces `StrictHostKeyChecking=yes` (never disabled).
   - Syncs `docker-compose.yml`, `docker-compose.prod.yml`, `deploy/caddy/Caddyfile`, and `deploy/keycloak/*` cleanly (never overwrites `.env` on the host).
   - Checks `${DEPLOY_PATH}/.env` exists, renders `keycloak/prod-import/fitness-app-realm.json`, validates `docker compose -f docker-compose.yml -f docker-compose.prod.yml --env-file .env config -q` **before** touching running containers.
   - Pulls exact immutable images, runs `up -d --no-build --wait --wait-timeout 180`, checks `docker compose ps` and `https://${APP_DOMAIN}/`, and **does not** prune unrelated Docker images or volumes.

### Deployment Prerequisites (Target Single VM)
- 4+ GB RAM / 2+ vCPU Linux VM (`amd64` or `arm64`) with Docker Engine & Compose plugin installed.
- DNS `A`/`AAAA` records pointing `APP_DOMAIN` and `AUTH_DOMAIN` to the VM (`80` and `443` open).
- Existing `${DEPLOY_PATH}/.env` (`chmod 600`) populated with production Neon PostgreSQL, MongoDB Atlas, `GEMINI_KEY`, `KEYCLOAK_ADMIN_PASSWORD`, and `INTERNAL_SERVICE_SECRET`.
- Neon PostgreSQL `users` schema aligned with `ddl-auto: validate`.

---

## 4. Required GitHub Configuration (Placeholders Only)

Create a GitHub Environment named `production` and set these **Secrets** and **Variables** (never commit real values):

| Kind | Name | Example / Placeholder | Purpose |
| :--- | :--- | :--- | :--- |
| **Secret** | `DEPLOY_HOST` | `203.0.113.10` or `vm.example.com` | Target VM hostname/IP |
| **Secret** | `DEPLOY_PORT` | `22` | SSH port (optional; defaults to `22`) |
| **Secret** | `DEPLOY_USER` | `deploy` | Non-root SSH user with Docker access |
| **Secret** | `DEPLOY_SSH_KEY` | `-----BEGIN OPENSSH PRIVATE KEY----- ...` | Dedicated CI deploy SSH private key |
| **Secret** | `DEPLOY_HOST_KEY` | `vm.example.com ssh-ed25519 AAAAC3...` | Output of `ssh-keyscan -H <host>` for strict host verification |
| **Secret** | `DEPLOY_PATH` | `/opt/aerofit` | Directory on VM holding `.env` and Compose files |
| **Variable** | `APP_DOMAIN` | `aerofit.example.com` | Public SPA domain baked into `frontend` build (`VITE_REDIRECT_URI`) |
| **Variable** | `AUTH_DOMAIN` | `auth.aerofit.example.com` | Public Keycloak domain baked into `frontend` build (`VITE_KEYCLOAK_URL`) |
| *(Built-in)* | `GITHUB_TOKEN` | Automatic per-run token | Pushes/pulls GHCR packages (`packages: write`) |

---

## 5. Failure Behavior & Rollback Procedure

### CI Failure Behavior
- `fail-fast: false` on `backend-test` so failures in multiple services report together in a single run instead of aborting sibling checks early.
- `docker-verify` skips safely if `backend-test` or `frontend-test` fails, while `ci-summary` still marks the workflow **Failed** cleanly.

### CD Rollback Procedure
Because every deployment tags images with immutable commit SHAs (`<github.sha>`):
1. Open **Actions → AeroFit Manual CD (Single-VM SSH) → Run workflow**.
2. Select **`action: rollback-to-tag`**.
3. Enter the previous known-good commit SHA in **`image_tag`** (e.g., `a1b2c3d...`).
4. Run on `main` — `build-and-push` is skipped, and the VM pulls and restarts the exact previous verified image set in under ~60 seconds.
5. *(Manual VM fallback)*:
   ```bash
   cd /opt/aerofit
   AEROFIT_IMAGE_PREFIX=ghcr.io/<owner>/ IMAGE_TAG=<previous_sha> \
     docker compose -f docker-compose.yml -f docker-compose.prod.yml --env-file .env up -d --no-build --wait
   ```

---

## 6. Free-Tier Runner & VM Considerations

- **GitHub Actions Runners (`ubuntu-latest`):** Standard public repos receive unlimited free minutes; private repos receive 2,000 free minutes/month. Change detection + `paths-ignore`/skipping doc edits + Maven/npm/Buildx GHA caches minimize runner minutes.
- **Image Build Offloading:** Building 6 Maven apps + Node SPA happens on GitHub's 7–16 GB RAM runner, **not** on the 4 GB VM — preventing VM CPU starvation and OOM spikes during deployments.
- **Single-Host Note:** `kafka-integration` runs `apache/kafka:4.3.1` in KRaft mode cleanly (~350–500 MB RAM) well within `ubuntu-latest` limits.

---

## 7. Local Validation Performed vs. Live GitHub Execution

- **Validated locally:**
  - YAML syntax verified via Ruby (`ruby -ryaml` → `WORKFLOW_YAML_OK`) on `.github/workflows/ci.yml` and `.github/workflows/cd.yml`.
  - Equivalent local commands verified passing: all 6 Maven test suites (`93/93`), frontend `lint` + `test` (`11/11`) + `build`, `docker compose config -q` (`base`/`dev`/`prod`), realm renderer (`render-prod-realm.sh`), preflight check (`preflight-prod.sh`), and Docker builds.
- **GitHub Execution Status:** Workflows are committed and pushed to `origin/main`; confirm the live `AeroFit CI` run in the repository **Actions** tab, and configure `DEPLOY_*` secrets + `APP_DOMAIN`/`AUTH_DOMAIN` variables before triggering manual `cd.yml`.
