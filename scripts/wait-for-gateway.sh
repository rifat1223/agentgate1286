#!/usr/bin/env bash
# Waits until the gateway is ready and the demo seeding (agents, tools, policy) has finished.
set -euo pipefail
BASE=${AGENTGATE_URL:-http://localhost:8080}
ADMIN="admin:${AGENTGATE_ADMIN_PASSWORD:-admin-dev-password}"
for i in $(seq 1 120); do
  if curl -fsS "$BASE/actuator/health/readiness" >/dev/null 2>&1 \
     && curl -fsS -u "$ADMIN" "$BASE/api/admin/policies/status" 2>/dev/null | grep -q '"activeVersion":[1-9]' \
     && curl -fsS -u "$ADMIN" "$BASE/api/admin/tools?size=1" 2>/dev/null | grep -q '"totalItems":[1-9]'; then
    echo "gateway ready after ${i} checks"
    exit 0
  fi
  sleep 2
done
echo "gateway did not become ready" >&2
docker compose logs --tail=200 gateway >&2 || true
exit 1
