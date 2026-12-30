#!/usr/bin/env sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "${SCRIPT_DIR}/../.." && pwd)"
TEMPLATE="${REPO_ROOT}/deploy/keycloak/fitness-app-realm.prod.template.json"
OUT_DIR="${REPO_ROOT}/keycloak/prod-import"
OUT_FILE="${OUT_DIR}/fitness-app-realm.json"

if [ -z "${APP_DOMAIN:-}" ]; then
  if [ -f "${REPO_ROOT}/.env" ]; then
    APP_DOMAIN="$(grep -E '^APP_DOMAIN=' "${REPO_ROOT}/.env" | head -n 1 | cut -d '=' -f2- | tr -d '"\r')"
  fi
fi

if [ -z "${APP_DOMAIN:-}" ]; then
  echo "Error: APP_DOMAIN must be set in the environment or .env before rendering the Keycloak production realm." >&2
  exit 1
fi

case "${APP_DOMAIN}" in
  *localhost*|*127.0.0.1*)
    echo "Error: APP_DOMAIN (${APP_DOMAIN}) must be a real HTTPS domain, not localhost." >&2
    exit 1
    ;;
esac

mkdir -p "${OUT_DIR}"
sed "s/__APP_DOMAIN__/${APP_DOMAIN}/g" "${TEMPLATE}" > "${OUT_FILE}"
echo "Rendered production Keycloak realm import at ${OUT_FILE} for https://${APP_DOMAIN}"
