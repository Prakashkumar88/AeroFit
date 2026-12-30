# AeroFit Cloud Deployment Plan (`AEROFIT_CLOUD_PLAN.md`)

> **Status:** Research & Provisioning Blueprint (**No cloud resources have been created.** Awaiting explicit user approval before provisioning any cloud infrastructure.)  
> **Goal:** Zero-cost (or near-zero-cost without surprise bills) single-VM HTTPS deployment for AeroFit using current verified official cloud documentation.

---

## 1. Application Resource Requirements (Measured vs. Estimated)

### Verified Measured Footprint (`docker stats --no-stream` on Docker Desktop `linux/arm64`)
All estimates below are anchored in real container measurements from [AEROFIT_DEPLOYMENT.md](AEROFIT_DEPLOYMENT.md) and [AEROFIT_VERIFICATION.md](AEROFIT_VERIFICATION.md):

| Component | Dev (`docker-compose.dev.yml`) | Prod (`docker-compose.prod.yml`) | Measured Idle RAM | Measured Warmed RAM | Prod `mem_limit` |
| :--- | :---: | :---: | :---: | :---: | :---: |
| `keycloak` (`26.8.4`) | Yes (`:8181`) | Yes (internal) | `637.6 MiB` | `802.2 MiB` | `896m` (`-Xmx384m`) |
| `aiservice` (Java 21) | Yes | Yes | `394.2 MiB` | `541.0 MiB` | `640m` |
| `kafka` (`4.3.1` KRaft) | Yes | Yes | `330.6 MiB` | `524.8 MiB` | `640m` (`-Xmx384m`) |
| `activityservice` (Java 21) | Yes | Yes | `299.7 MiB` | `474.2 MiB` | `576m` |
| `userservice` (Java 21) | Yes | Yes | `351.6 MiB` | `380.1 MiB` | `512m` |
| `eureka` (Java 21) | Yes | Yes | `301.8 MiB` | `347.3 MiB` | `384m` |
| `gateway` (WebFlux Netty) | Yes | Yes | `274.8 MiB` | `309.7 MiB` | `512m` |
| `configserver` (Java 21) | Yes | Yes | `209.4 MiB` | `251.1 MiB` | `320m` |
| `frontend` (`nginx-unprivileged`) | Yes (`:3000`) | Yes (internal) | `18.3 MiB` | `18.5 MiB` | `128m` |
| `caddy` (`2.9-alpine` TLS) | No | Yes (`80`/`443`) | — | *~30–40 MiB est.* | `128m` |
| `postgres` (`17-alpine`) | Yes | **External (Neon)** | `30.9 MiB` | `90.8 MiB` | *(off-VM)* |
| `mongo` (`8.0`) | Yes | **External (Atlas)** | `152.0 MiB` | `130.9 MiB` | *(off-VM)* |
| **Total (Prod 10 containers + external DBs)** | — | **10 containers** | **~2.75 GiB** | **~3.60 GiB** | **Sum caps: ~4.74 GiB** |
| **Total (All-on-VM 12 containers w/ local DBs)** | **11 containers** | **12 containers** | **~2.93 GiB** | **~3.82 GiB** | **~5.2+ GiB w/ OS** |

### Architecture, CPU, Disk & Spike Analysis
- **CPU Architecture Compatibility:** **Both `linux/arm64` and `linux/amd64` are supported.** All 7 custom Dockerfiles (`maven:3.9.12-eclipse-temurin-21-alpine`, `eclipse-temurin:21-jre-alpine`, `node:24-alpine`, `nginxinc/nginx-unprivileged:1.27-alpine`) plus `apache/kafka:4.3.1`, `quay.io/keycloak/keycloak:26.8.4`, and `caddy:2.9-alpine` ship multi-arch ARM64/AMD64 manifests, and the full 11-container stack was built and verified end-to-end on `linux/arm64`.
- **Minimum vs. Recommended VM Sizing:**
  - **1 GB RAM VMs (AWS micro / GCP `e2-micro` / Azure `B1s`/`B2pts_v2`/`B2ats_v2`):** **Cannot run AeroFit.** `keycloak` (`638–802 MiB`) + `kafka` (`331–525 MiB`) alone exceed `1 GiB` before any microservice boots.
  - **Minimum for Full Stack (`Option B`):** **6 GB+ RAM, 2+ vCPUs** cleanly (`4 GB RAM` leaves `<400 MiB` for OS/kernel once warmed to `3.60 GiB` unless heaps are trimmed and Config Server/Eureka are removed under `Option D`).
  - **Recommended:** **8–12 GB RAM, 2–4 vCPUs, 30+ GB disk** (allows comfortable JVM startup headroom, swap-free GC, and future traffic spikes).
- **Startup Memory & CPU Spikes:** Simultaneous Spring Boot + Hibernate (`userservice`) + Quarkus (`keycloak`) + KRaft (`kafka`) initialization briefly spikes CPU to ~2 cores and RSS ~15–25% above idle; Compose tiered `depends_on: condition: service_healthy` staggers startup to prevent CPU contention. **Note:** Do **not** build Docker images on a small VM—offload image builds to GitHub Actions (`.github/workflows/cd.yml`) and only `docker compose pull` prebuilt GHCR images on the VM.
- **Disk Requirements:** ~3.5 GB pulled container layers + 1–2 GB `kafka_data` + ~250 MB `keycloak_data`/`caddy_data` + OS/logs = **~12–15 GB used**, recommend **30–50 GB**.
- **What Should Be Measured Locally Before Selecting a Small VM:**
  - If ever targeting a strict `4 GiB` fallback VM, locally measure `docker compose -f docker-compose.yml -f docker-compose.prod.yml` with explicit `-Xmx192m`/`-Xmx256m` + `-XX:MaxMetaspaceSize=128m` overrides via `docker stats` under concurrent `/api/activities` bursts to prove RSS stays under `3.4 GiB`. (On an OCI `12 GiB` A1 VM, no aggressive heap starvation is needed.)

---

## 2. Current Cloud Provider Comparison (Official Documentation)

> **Account Eligibility Disclaimer:** Your existing AWS account's exact Free Tier status **cannot be verified without inspecting your AWS Billing & Cost Management console** (`Account Creation Date` + `Credits` + `Free Tier` pages). Do not assume eligibility before checking it.

| Provider / Offer | VM Type | CPU & RAM | Disk | Network Egress | Duration | Eligibility & Payment | Region & Capacity / Idle Risks | Fits AeroFit? |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Oracle Cloud (OCI) Always Free** | `VM.Standard.A1.Flex` (ARM64) *(plus `E2.1.Micro` 1GB AMD)* | **2 OCPUs, 12 GB RAM** *(1,500 OCPU-hrs & 9,000 GB-hrs/mo)* | **200 GB** Always Free Block Volume total | **10 TB/month** outbound | **Permanent** (Always Free, no expiry) | Credit/debit card verification at signup (pre-auth hold refunded; prepaid cards often rejected) | Must deploy in **Home Region**; popular regions frequently hit `Out of host capacity`. **Idle reclamation:** Always Free VMs stopped if CPU <20%, net <20%, AND (A1) RAM <20% for 7 days (avoidable via PAYG upgrade + \$0 budget alert) | **YES — Best permanent `$0/mo` fit** |
| **AWS — Account Created ≥ Jul 15, 2025 (Free Account Plan)** | Free-tier eligible (`t3.micro`, `t3.small`, `t4g.micro`, `t4g.small`, flex sizes) | Typically `1–2 vCPU`, `1–2 GB RAM` (larger `t4g.medium` consumes credits faster) | EBS billed against credits (~30 GB gp3 covered briefly) | Egress billed against credits | **6 months max** or until **`$100–$200` credits** run out | New accounts on Free Plan; card verified; auto-closes/expires at limit instead of surprise billing | Region-dependent pricing; `T3` Unlimited surplus CPU credits (~`$0.05/vCPU-hr`) burn credits faster under Java startup spikes | **Temporary only (≤6 mos); expires** |
| **AWS — Existing Account Created < Jul 15, 2025** | `t2.micro` or `t3.micro` (region-dependent) | **1–2 vCPU, ONLY 1 GB RAM** | `30 GB` EBS (12 mos only) | `100 GB/mo` (12 mos only) | **12 months from signup date**; `$0` free EC2 afterward | **Automatically converts to paid on-demand after 12 months!** | **Major surprise-bill risk** if your existing account is >12 months old (`t3.medium` 4 GB costs ~`$30+/mo` + IPv4 ~`$3.60/mo` + EBS) | **No (`1 GB` too small & high bill risk if expired)** |
| **Google Cloud Always Free** | `e2-micro` (x86) *(plus `$300` 90-day trial for new accounts)* | `2 vCPU` shared, **ONLY 1 GB RAM** | `30 GB` `pd-standard` ONLY *(defaults to paid `pd-balanced`)* | **1 GB/month** NA egress (excludes China/AU) | **Permanent** (`e2-micro`) / **90 days** (`$300` trial) | Card required; accidental `pd-balanced` or wrong region bills immediately | **US regions ONLY** (`us-west1`, `us-central1`, `us-east1`). **External IPv4 is billed hourly (~`$3.65/mo`)** unless disabled (`--no-address` + Cloudflare Tunnel) | **No (`1 GB` RAM & `1 GB/mo` egress too small)** |
| **Azure for Students / GitHub Student Pack** | `B1s`, `B2pts_v2` (ARM), `B2ats_v2` (AMD) free 12 mos + **`$100` credit** | Free VMs: **1 GiB RAM ONLY** (`1–2 vCPU`); larger `4–8 GB` VM uses `$100` credit (~`$25–$40/mo`) | `64 GB` P6 x2 free 12 mos (or credit) | `15–100 GB` | **12 months** (`$100` student credit renewable annually while enrolled; free VMs 12 mos) | **No credit card required** with `.edu` / school verification (`18+`) via Azure for Students or GitHub Student Pack | Burstable CPU credits on B-series; once `$100` credit drains, paid VM stops/suspends without card | **Good temporary fallback (no card), not permanent** |
| **DigitalOcean (GitHub Student Pack)** | Droplet (`4 GB` / `8 GB` Basic AMD/Intel) | `2–4 vCPU`, `4–8 GB RAM` (paid from pack credits) | `80–160 GB` SSD | `4–5 TB` | **1 year** (`$100–$200` pack promo credits) | Student verification + card/PayPal billing verification | **Surprise bill risk** after credit expires or if card is left active past 12 months (`$24–$48/mo`) | **Viable 3–12 mo fallback; not permanently free** |

### Managed Free-Tier Databases & AI Quota (Official Limits)
- **Neon PostgreSQL Free Plan ([neon.com](https://neon.com)):** **1 GB storage/project**, **100 CU-hours/month**, scale-to-zero after 5 min inactivity (~1–2s cold wake), 5 GB transfer, no card required. Fits `userservice` easily.
- **MongoDB Atlas M0 Free Cluster ([mongodb.com](https://www.mongodb.com)):** **512 MB storage**, shared RAM/CPU, max 500 connections, ~100 ops/s threshold, 10 GB/7-day transfer, 1 free M0 cluster per project, pauses after 30 days of zero connections. Can host both `fitnessMicroDB` and `aiRecommendations` DBs on one M0 cluster cleanly.
- **Google Gemini API Free Tier ([ai.google.dev](https://ai.google.dev)):** `$0` up to per-project RPM/TPM/RPD rate caps (`gemini-2.5-flash` / `gemini-3-flash-preview` subject to model availability in AI Studio; **note:** Free Tier prompts/responses may be reviewed/used for model improvement).

### Official Source Links Verified
- Oracle Always Free Resources: https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm
- AWS Free Tier & Free Account Plan: https://aws.amazon.com/free/ | https://docs.aws.amazon.com/awsaccountbilling/latest/aboutv2/free-tier-account-plan.html
- AWS EC2 Free Tier & Burstable Credits: https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/free-tier-limits.html | https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/burstable-credits-baseline-concepts.html
- Google Cloud Free Program: https://cloud.google.com/free
- Azure for Students & Free VMs: https://azure.microsoft.com/en-us/free/students | https://learn.microsoft.com/en-us/azure/cost-management-billing/manage/free-services
- GitHub Student Developer Pack: https://education.github.com/pack

---

## 3. Architecture Options Comparison

| Criterion | Option A: Entire App + Local DBs on One VM | Option B: App + Keycloak + Kafka on One VM + External Managed DBs | Option C: Split Across Multiple Free PaaS Platforms | Option D: Resource-Optimized Single VM (Drop Eureka + Config Server, External DBs) |
| :--- | :--- | :--- | :--- | :--- |
| **Setup** | All 12 containers including `postgres` & `mongo` on VM | **10 containers on VM** + Neon PG Free + Atlas M0 + Gemini Free | Static host + 4 PaaS dynos + external Kafka/Keycloak | Drop `eureka` & `configserver`; route Gateway via Docker DNS + env |
| **Cost** | `$0` on OCI A1 | **`$0` on OCI A1** (Neon/Atlas M0/Gemini Free) | `$0` impractical (no permanent free Kafka or Keycloak) | `$0` on OCI A1; cheaper (~`$24/mo`) on credit VMs |
| **Memory** | ~`3.82 GiB` warmed (+ DB growth) | **~`3.60 GiB` warmed (saves ~220–400 MB & DB page cache)** | Fragmented `512 MB` service limits crash JVMs | ~`2.98 GiB` warmed (saves ~`598 MiB`: `eureka` `347` + `configserver` `251`) |
| **Complexity** | Low (single Compose), manual DB backup scripts | **Low-Medium (single Compose + managed DB URIs)** | Very High (CORS, mTLS/JWKS, sleeping cold-starts, split CI) | Medium (requires removing `@LoadBalanced` `http://USER-SERVICE` hardcoding) |
| **Reliability** | Local disk SPOF if VM disk fills/corrupts | **Better (Neon PITR 6h & Atlas managed replica)** | Poor (free PaaS sleep kills Kafka consumers & Eureka) | Good (fewer containers, fewer startup hops) |
| **Security** | DBs private on `aerofit-net` | **TLS connections to Neon/Atlas + private `aerofit-net`** | Higher attack surface across public PaaS URLs | Same as Option B |
| **Maintenance** | Manual Postgres/Mongo upgrades & backups | **Zero DB engine patching** | Very high drift across 5 vendors | Low |
| **Resume Value** | High | **Highest — preserves full Spring Cloud + Kafka + Keycloak + managed DBs** | Messy & brittle | Loses Spring Cloud Eureka + Config Server showcase |
| **Free-Limit Risk** | Disk/RAM spikes during backups | Neon `1 GB` / `100 CU-h` & Atlas `512 MB` plenty for portfolio | Exceeds free sleep/Kafka limits immediately | Lowest VM RAM risk |

### Explicit Dependency Check Before Removing Eureka or Config Server (Option D Trade-Off)
Inspecting the actual code shows removing Eureka/Config Server is **not** a flag flip:
1. [gateway-service.yaml](configserver/src/main/resources/config/gateway-service.yaml) routes to `lb://USER-SERVICE`, `lb://ACTIVITY-SERVICE`, `lb://AI-SERVICE` and injects `USER_SERVICE_BASE_URL=http://USER-SERVICE`.
2. [WebClientConfig.java](activityservice/src/main/java/com/fitness/activityservice/config/WebClientConfig.java) inside `activityservice` uses `@LoadBalanced WebClient.Builder` with hardcoded `.baseUrl("http://USER-SERVICE")`. Disabling Eureka without changing that Java bean would break activity creation validation (`UnknownHostException: USER-SERVICE`).
3. Removing `configserver` would require duplicating all Config Server YAML properties into each service or Compose environment block.

Because **OCI Always Free (`2 OCPUs / 12 GB RAM`)** easily covers `~3.60 GiB` with `>8 GiB` to spare, **preserving Eureka & Config Server under Option B is clearly superior**; **Option D** is retained strictly as an emergency fallback if you ever deploy onto a tight `4 GB` credit VM.

---

## 4. Recommendation

- **Recommended Option:** **Option B** — **Oracle Cloud Infrastructure (OCI) Always Free `VM.Standard.A1.Flex` (ARM64, 2 OCPUs, 12 GB RAM, 50 GB Boot Volume)** + **Neon PostgreSQL Free** + **MongoDB Atlas M0** + **Google Gemini API Free Tier**.
- **Recommended Region Selection Criteria:** Choose an OCI **Home Region** near you *with active A1 capacity* (note: older tier-1 regions like Mumbai `ap-mumbai-1`, Singapore `ap-singapore-1`, Ashburn `us-ashburn-1` often show `Out of host capacity` for A1; check availability or pick a nearby secondary region like Hyderabad `ap-hyderabad-1` if in India, since **your Home Region cannot be changed after signup**).
- **VM Architecture:** `linux/arm64` (`Ubuntu 24.04 Minimal ARM64`) — already built and end-to-end verified locally on ARM64 Docker Desktop.
- **Resource Budget on 12 GB VM:**
  - `10` AeroFit/infra containers (`docker-compose.prod.yml`): `~3.60 GiB` warmed RSS (capped safely below `~4.74 GiB` sum of `mem_limit`s)
  - Ubuntu 24.04 OS + Docker daemon + SSH: `~350–450 MiB`
  - **Free headroom:** `~7.5+ GiB` RAM, `50 GB` boot disk (out of `200 GB` Always Free quota), `10 TB/month` egress.
- **Expected Monthly Cost Range:** **`$0.00 / month`** *if and only if* all resources stay within Always Free bounds (1 VM ≤ 2 OCPU / 12 GB, ≤ 200 GB total block storage, ≤ 10 TB egress, no extra public IPs/load balancers, Neon ≤ 1 GB / 100 CU-hr, Atlas M0 512 MB, Gemini Free Tier).
- **Honest Cost & Capacity Guarantee:** Zero cost **cannot be 100% blindly guaranteed** without account/billing alerts:
  1. OCI requires a **valid credit/debit card** at registration (temporary verification hold only; upgrading to PAYG stops 7-day idle reclamation, though exceeding Always Free limits on PAYG bills your card — mitigated by strict OCI `$1` Budget Alerts and pinning only 1 `2 OCPU / 12 GB` A1 VM).
  2. Note on OCI 7-day idle reclamation on Free Tier accounts: our warmed stack uses `~3.6 GiB / 12 GiB` (`~30%` memory, exceeding the `<20%` A1 memory threshold), OR use **4–8 GB** allocation (`6–8 GB` still leaves `2.5–4.5 GiB` free AND pushes idle memory to `45–60%`, cleanly above OCI's `20%` idle memory trigger) plus UptimeRobot 5-min pings!
- **Fallback If OCI A1 Capacity Is Unavailable or Signup Card Fails:**
  - **Fallback 1 (Zero Credit Card):** **Azure for Students** (`$100` 12-month credit, `.edu` email, no card) running a 4–8 GB Ubuntu VM (using Option D if 4 GB, Option B if 8 GB) — temporarily free until credits run out (typically ~2–4 months on 4–8 GB B-series).
  - **Fallback 2 (GitHub Student Pack):** **DigitalOcean `$100–$200` 1-year credit** running a `4 GB` (Option D) or `8 GB` (Option B) Droplet, then destroying the Droplet before credit expiry so the card is never billed.
  - **Fallback 3 (Existing AWS Account):** Inspect AWS Billing Console first (`Account Creation Date` + `Credits`); use **only** if under the post-Jul-2025 Free Account Plan with active credits and a hard billing check.

---

## 5. Step-by-Step Provisioning & Deployment Plan (Do Not Execute Until Approved)

### Phase A: Cloud Account, Managed DBs & DNS (No Cost)
1. **Rotate Credentials First:** Generate a fresh Gemini API key in Google AI Studio ([aistudio.google.com](https://aistudio.google.com)) and rotate DB passwords before setting up production.
2. **Create Neon PostgreSQL Free Project:** Select region nearest your OCI region, enable `sslmode=require`, copy `USER_DB_URL`, `USER_DB_USERNAME`, `USER_DB_PASSWORD`, and apply the confirmed `users` schema (`keycloak_id` unique/non-null) before `ddl-auto: validate`. *(Optionally create a separate `keycloak` database in Neon for externalized Keycloak persistence.)*
3. **Create MongoDB Atlas M0 Free Cluster:** Select same/nearby cloud region, create dedicated least-privilege DB user, allow your OCI VM's static public IP (never permanent `0.0.0.0/0` once VM IP is known), copy `ACTIVITY_MONGODB_URI` (`fitnessMicroDB`) and `AI_MONGODB_URI` (`aiRecommendations`).
4. **Configure DNS (`APP_DOMAIN` & `AUTH_DOMAIN`):** Point two `A` records (`aerofit.<your-domain>` and `auth.<your-domain>`, e.g. via free DuckDNS subdomains or GitHub Student Pack domain) to your VM public IPv4.

### Phase B: OCI VM Provisioning (Manual Console Steps)
1. Create OCI account in a nearby Home Region → **Compute → Instances → Create Instance**:
   - Name: `aerofit-prod`
   - Image: **Ubuntu 24.04 Minimal (ARM64 / aarch64)**
   - Shape: **`VM.Standard.A1.Flex`**, **2 OCPUs**, **8 GB or 12 GB RAM** *(stay ≤ 2 OCPUs / 12 GB total in tenancy! Note `8 GB` keeps RAM usage >40% to avoid idle reclamation while giving >4 GB free headroom)*
   - Boot Volume: **50 GB** (unchecked backups or within 200 GB free block budget; verify Always Free badge)
   - Networking: Existing/new VCN public subnet with **1 Ephemeral/Reserved Public IPv4** (Always Free includes 1 public IP per instance)
   - SSH Key: Paste your local `ssh-ed25519` public key (**no password SSH**).

### Phase C: Security Group / VCN & Host Firewall Rules
Configure **OCI VCN Security List / NSG** AND Ubuntu **`ufw`**:

| Direction | Port / Protocol | Source | Purpose | Expose? |
| :--- | :---: | :--- | :--- | :---: |
| Inbound | `22 / TCP` | **Your Home IP/32 only** *(avoid `0.0.0.0/0`)* | SSH deploy / admin tunnel | Restricted |
| Inbound | `80 / TCP` | `0.0.0.0/0` | Caddy ACME HTTP-01 + HTTP→HTTPS redirect | **Yes** |
| Inbound | `443 / TCP` | `0.0.0.0/0` | Caddy HTTPS (`APP_DOMAIN` & `AUTH_DOMAIN`) | **Yes** |
| Inbound | `8080–8083, 8761, 8888, 9092, 8181` | **BLOCKED externally** | Docker internal `aerofit-net` only | **NO** |

### Phase D: SSH Access & VM Bootstrap (Run on VM)
```bash
# 1. Harden SSH & firewall
sudo apt-get update && sudo apt-get upgrade -y
sudo ufw allow OpenSSH   # or restrict: sudo ufw allow from <YOUR_IP>/32 to any port 22
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw enable

# 2. Install Docker Engine & Docker Compose plugin (official Docker apt repo for Ubuntu ARM64)
sudo apt-get install -y ca-certificates curl
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | sudo tee /etc/apt/sources.list.d/docker.list >/dev/null
sudo apt-get update && sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo usermod -aG docker "$USER"
```
- **Admin UI Access (Keycloak `/admin`):** Kept blocked (`403`) on `Caddyfile`; access securely over SSH tunnel when needed:
  ```bash
  ssh -N -L 9080:127.0.0.1:8080 <user>@<vm-ip>  # via docker exec / internal forward if needed
  ```

### Phase E: Production Environment, Realm Render & Deployment
On the VM in `/opt/aerofit`:
1. Copy [.env.example](.env.example) → `/opt/aerofit/.env` (`chmod 600 /opt/aerofit/.env`) and populate real values:
   - `APP_DOMAIN`, `AUTH_DOMAIN`
   - `KEYCLOAK_ADMIN`, `KEYCLOAK_ADMIN_PASSWORD`
   - `INTERNAL_SERVICE_SECRET` (`openssl rand -hex 32`)
   - `USER_DB_URL` (`?sslmode=require`), `USER_DB_USERNAME`, `USER_DB_PASSWORD`
   - `ACTIVITY_MONGODB_URI`, `AI_MONGODB_URI`
   - `GEMINI_KEY`
2. Render production Keycloak realm (`https://${APP_DOMAIN}/*`, zero `localhost` origins):
   ```bash
   ./deploy/keycloak/render-prod-realm.sh
   ```
3. Validate merged config and deploy via prebuilt GHCR images (via [.github/workflows/cd.yml](.github/workflows/cd.yml) `workflow_dispatch`, or directly on the VM):
   ```bash
   docker compose -f docker-compose.yml -f docker-compose.prod.yml --env-file .env config -q
   AEROFIT_IMAGE_PREFIX=ghcr.io/<owner>/ IMAGE_TAG=<sha> \
     docker compose -f docker-compose.yml -f docker-compose.prod.yml --env-file .env pull
   AEROFIT_IMAGE_PREFIX=ghcr.io/<owner>/ IMAGE_TAG=<sha> \
     docker compose -f docker-compose.yml -f docker-compose.prod.yml --env-file .env up -d --no-build --wait --wait-timeout 180
   ```

### Phase F: Health Verification, Backups & Rollback
- **Verify Live HTTPS & Services:**
  ```bash
  docker compose -f docker-compose.yml -f docker-compose.prod.yml ps
  curl -fsSI "https://${APP_DOMAIN}/"                                                     # 200 OK + valid Let's Encrypt TLS
  curl -s -o /dev/null -w "%{http_code}\n" "https://${APP_DOMAIN}/actuator/health"        # Expected: 404 (blocked)
  curl -s -o /dev/null -w "%{http_code}\n" "https://${APP_DOMAIN}/api/activities"         # Expected: 401
  curl -fsS "https://${AUTH_DOMAIN}/realms/fitness-app/.well-known/openid-configuration"  # Expected: 200 JSON
  ```
- **Backups:** Use Neon branch/PITR + periodic `pg_dump` and `mongodump` exports off-host, plus persist Docker volumes `caddy_data` (avoids Let's Encrypt rate limits) and `keycloak_data` (or Neon `keycloak` DB).
- **Rollback:** Trigger GitHub Actions `AeroFit Manual CD` → `action: rollback-to-tag` with previous `<github.sha>`, or run `up -d` with the previous `IMAGE_TAG` on the VM.

---

## 6. Cost-Safety Checklist & Cleanup Instructions

### Cost-Safety Checklist (Complete Before Running Production)
- [ ] **OCI Budget Alert Set:** Create a `$1` monthly OCI Billing Budget + email alert so any accidental non-free resource emails immediately.
- [ ] **Single A1 Shape Verified:** Confirm tenancy uses **≤ 2 OCPUs and ≤ 12 GB RAM total** (delete unused default boot volumes/instances!).
- [ ] **No Paid Extras Added:** Zero OCI Load Balancers, zero NAT Gateways, zero extra reserved public IPs, total Block Volumes `<= 200 GB`.
- [ ] **Zero Secrets in Git:** `.env` exists only on the VM (`chmod 600`); `keycloak/prod-import/` stays gitignored.
- [ ] **GitHub Environment Secrets Scoped:** Only `DEPLOY_*` secrets added to `production` environment; `cd.yml` remains manual `workflow_dispatch`.

### Cleanup / Teardown Instructions (Zero Ongoing Cost)
1. **Stop & Remove Containers/Volumes on VM:**
   ```bash
   cd /opt/aerofit
   docker compose -f docker-compose.yml -f docker-compose.prod.yml down -v
   ```
2. **Terminate OCI Resources:** In OCI Console → **Terminate Instance** AND check **Delete attached Boot Volume** (unattached boot volumes consume block quota or can bill if over `200 GB`). Delete unused VCN public IPs.
3. **Clean Up External Free Tiers (if retiring project):** Pause/delete the MongoDB Atlas M0 cluster, archive/delete the Neon project, and revoke the Gemini API key in Google AI Studio.
