#!/usr/bin/env sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "${SCRIPT_DIR}/.." && pwd)"
ENV_FILE="${REPO_ROOT}/.env"

if [ ! -f "${ENV_FILE}" ]; then
  echo "Error: ${ENV_FILE} not found. Copy .env.example to .env and fill real values first." >&2
  exit 1
fi

get_env_val() {
  grep -E "^$1=" "${ENV_FILE}" | head -n 1 | cut -d '=' -f2- | tr -d '"\r' || true
}

REQUIRED_VARS="APP_DOMAIN AUTH_DOMAIN KEYCLOAK_ADMIN_PASSWORD INTERNAL_SERVICE_SECRET USER_DB_URL USER_DB_USERNAME USER_DB_PASSWORD ACTIVITY_MONGODB_URI AI_MONGODB_URI GEMINI_KEY"

for var in ${REQUIRED_VARS}; do
  val="$(get_env_val "${var}")"
  if [ -z "${val}" ]; then
    echo "Error: ${var} is missing or empty in .env" >&2
    exit 1
  fi
  case "${val}" in
    replace-with-*|*changeme*|*example.com*)
      echo "Error: ${var} still contains a placeholder value in .env" >&2
      exit 1
      ;;
  esac
done

APP_DOM="$(get_env_val APP_DOMAIN)"
AUTH_DOM="$(get_env_val AUTH_DOMAIN)"
case "${APP_DOM}${AUTH_DOM}" in
  *localhost*|*127.0.0.1*)
    echo "Error: APP_DOMAIN and AUTH_DOMAIN must be public HTTPS hostnames, not localhost." >&2
    exit 1
    ;;
esac

chmod +x "${REPO_ROOT}/deploy/keycloak/render-prod-realm.sh"
"${REPO_ROOT}/deploy/keycloak/render-prod-realm.sh"

docker compose -f "${REPO_ROOT}/docker-compose.yml" -f "${REPO_ROOT}/docker-compose.prod.yml" --env-file "${ENV_FILE}" config -q
echo "Preflight passed: production environment, Keycloak realm import, and Docker Compose config are valid."
