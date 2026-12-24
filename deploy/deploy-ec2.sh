#!/usr/bin/env bash
set -euo pipefail

# Non-root deploy script for NFP Digital Banking on AWS EC2.
# Run as the dedicated 'deploy' user (member of 'docker' group) inside /opt/nfp-bank.

APP_DIR="${APP_DIR:-/opt/nfp-bank}"
BRANCH="${BRANCH:-main}"

cd "$APP_DIR"

if [[ ! -f .env ]]; then
  echo "ERROR: .env file not found in $APP_DIR" >&2
  exit 1
fi

echo "[1/4] Pulling latest code from $BRANCH..."
git fetch origin "$BRANCH"
git checkout "$BRANCH"
git pull --ff-only origin "$BRANCH"

echo "[2/4] Building production Docker images..."
docker compose -f docker-compose.yml -f docker-compose.prod.yml build

echo "[3/4] Rolling containers..."
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --remove-orphans

echo "[4/4] Verifying local backend health endpoint..."
for i in $(seq 1 20); do
  if curl -fsS http://127.0.0.1:8080/actuator/health | grep -q '"status":"UP"'; then
    echo "Deploy succeeded: backend is UP."
    exit 0
  fi
  sleep 3
done

echo "ERROR: Backend failed health check after deployment." >&2
docker compose -f docker-compose.yml -f docker-compose.prod.yml logs --tail=50 backend
exit 1
