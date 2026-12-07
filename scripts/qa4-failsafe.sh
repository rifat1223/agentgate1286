#!/usr/bin/env bash
# QA4 fail-safe availability measure.
# Stops PostgreSQL (the policy store) and checks that:
#   - a LOW risk tool (kb_search) keeps working on the last known policies,
#   - a MEDIUM risk tool (send_message) and a HIGH risk tool (issue_refund) fail closed,
#   - with --full: after 5 minutes the LOW risk tool fails closed too.
# Then starts PostgreSQL again and checks the audit chain still verifies (calls made during
# the outage were spooled and written afterwards).
# Usage: scripts/qa4-failsafe.sh [--full]
set -euo pipefail
cd "$(dirname "$0")/.."
BASE=${AGENTGATE_URL:-http://localhost:8080}
OUT=${OUT:-evidence/raw/qa4.txt}
FULL=${1:-}
mkdir -p "$(dirname "$OUT")"

run() {
python3 - "$BASE" "$1" <<'EOF'
import sys, os
sys.path.insert(0, "agents")
from agentgate_client import Gateway, classify
base, step = sys.argv[1], sys.argv[2]
gw = Gateway(base)
token = open("/tmp/agentgate-qa4-token").read().strip() if step != "token" else None
if step == "token":
    open("/tmp/agentgate-qa4-token", "w").write(gw.token("support-bot", os.environ.get("SUPPORT_BOT_SECRET", "support-bot-dev-secret")))
    sys.exit(0)
calls = {
    "low": ("kb_search", {"query": "refund"}),
    "medium": ("send_message", {"customerId": "C1001", "channel": "email", "text": "test"}),
    "high": ("issue_refund", {"orderId": "O5001", "customerId": "C1001", "amount": 100, "currency": "BDT", "reason": "qa4 test"}),
}
tool, args = calls[step]
status, body, _ = gw.call(token, tool, args, user="C1001", mode="async")
verdict = classify(status, body)
reason = ((body or {}).get("result", {}).get("structuredContent") or {}).get("agentgate", {}).get("status", "")
print(f"{step:6} {tool:14} -> {verdict} {reason}")
EOF
}

{
echo "== QA4 run $(date -Iseconds)"
run token
echo "-- database up"
run low; run medium
echo "-- stopping postgres"
docker compose stop postgres >/dev/null
sleep 12  # up to one refresh interval (5 s) plus the 2 s connection timeout, with margin
LOW=$(run low); MED=$(run medium); HIGH=$(run high)
echo "$LOW"; echo "$MED"; echo "$HIGH"
PASS=1
[[ "$LOW" == *PASSED* ]] || PASS=0
[[ "$MED" == *POLICY_STORE_UNAVAILABLE* ]] || PASS=0
[[ "$HIGH" == *POLICY_STORE_UNAVAILABLE* ]] || PASS=0
if [ "$FULL" = "--full" ]; then
  echo "-- waiting 5 minutes for the low-risk grace period to end"
  sleep 300
  LATE=$(run low); echo "$LATE"
  [[ "$LATE" == *POLICY_STORE_UNAVAILABLE* ]] || PASS=0
fi
echo "-- starting postgres"
docker compose start postgres >/dev/null
sleep 12
curl -fsS -u "auditor:${AGENTGATE_AUDITOR_PASSWORD:-auditor-dev-password}" "$BASE/api/admin/audit/verify"; echo
if [ "$PASS" = 1 ]; then echo "QA4 PASS"; else echo "QA4 FAIL"; fi
[ "$PASS" = 1 ]
} 2>&1 | tee "$OUT"
exit "${PIPESTATUS[0]}"
