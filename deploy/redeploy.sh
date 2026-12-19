#!/bin/sh
# Redeploy Tereka Online on the production host.
#
# Pulls the latest committed revision, rebuilds the git-ignored frontend bundle (dist-vite) that Caddy
# serves, then rebuilds and restarts the stack. Run from anywhere inside the repo:
#     ./deploy/redeploy.sh
#
# Assumes the first deploy is done (see deploy/first-deploy.md) and deploy/hetzner.env exists.
set -eu

# Resolve the repo root (this script lives in <repo>/deploy).
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$REPO_ROOT"

ENV_FILE="deploy/hetzner.env"
COMPOSE="docker compose --env-file $ENV_FILE -f docker-compose.yml -f docker-compose.prod.yml"

if [ ! -f "$ENV_FILE" ]; then
    echo "ERROR: $ENV_FILE not found. Copy deploy/hetzner.env.example and fill in secrets first." >&2
    exit 1
fi

echo "==> Pulling latest committed revision"
git pull --ff-only

echo "==> Installing dependencies and rebuilding the production frontend bundle (dist-vite)"
BUILD_DIR="$(mktemp -d "$REPO_ROOT/.frontend-release.XXXXXX")"
trap 'rm -rf -- "$BUILD_DIR"' EXIT
npm ci
SACCO_VITE_OUT_DIR="$BUILD_DIR/dist" npm run build:vite
for asset in index.html tereka-classic-app.js portal/index.html portal/portal.js portal/portal.css; do
    if [ ! -s "$BUILD_DIR/dist/$asset" ]; then
        echo "ERROR: frontend build did not produce a nonempty $asset" >&2
        exit 1
    fi
done

echo "==> Rebuilding and restarting the stack"
# shellcheck disable=SC2086
$COMPOSE up -d --build

echo "==> Waiting for the backend to report healthy"
DOMAIN_VALUE="$(grep -E '^DOMAIN=' "$ENV_FILE" | cut -d= -f2- | tr -d '\r')"
ok=0
i=1
while [ "$i" -le 30 ]; do
    if curl -fsS --max-time 5 "https://${DOMAIN_VALUE}/actuator/health/readiness" | grep -q '"status":"UP"'; then
        ok=1
        break
    fi
    sleep 5
    i=$((i + 1))
done

# shellcheck disable=SC2086
$COMPOSE ps

if [ "$ok" -ne 1 ]; then
    echo "ERROR: backend readiness did not pass after 30 attempts. Check logs:" >&2
    echo "  $COMPOSE logs --tail=100 backend" >&2
    exit 1
fi

echo "==> Publishing the verified frontend bundle"
if [ -e dist-vite ]; then
    mv -T dist-vite "$BUILD_DIR/previous"
fi
if ! mv -T "$BUILD_DIR/dist" dist-vite; then
    if [ -e "$BUILD_DIR/previous" ]; then
        if ! mv -T "$BUILD_DIR/previous" dist-vite; then
            trap - EXIT
            echo "ERROR: restore the previous bundle from $BUILD_DIR/previous" >&2
        fi
    fi
    exit 1
fi

verify_frontend() {
    curl -fsS --max-time 15 "https://${DOMAIN_VALUE}$1" -o "$BUILD_DIR/response" &&
        cmp -s "dist-vite/$2" "$BUILD_DIR/response"
}

if ! verify_frontend /portal/ portal/index.html ||
   ! verify_frontend /portal/portal.js portal/portal.js ||
   ! verify_frontend /portal/portal.css portal/portal.css ||
   ! verify_frontend '/?workspace=portal' index.html ||
   ! verify_frontend /tereka-classic-app.js tereka-classic-app.js; then
    trap - EXIT
    echo "ERROR: the live portal or its assets differ from the built release. Working files: $BUILD_DIR" >&2
    exit 1
fi

echo "==> Deploy OK: backend readiness, portal pages, and frontend assets verified"
