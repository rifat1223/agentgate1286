#!/usr/bin/env bash
# QA3 auditability measure.
#  1. For the most recent call, fetch the plain-language explanation and time how long it takes.
#  2. Verify the hash chain (expect: intact).
#  3. Edit one stored audit row directly in PostgreSQL (as an insider would).
#  4. Verify again (expect: tampering detected at that row), then put the row back.
# Usage: scripts/qa3-audit.sh   (needs the stack from docker compose up, plus curl and python3)
set -euo pipefail
BASE=${AGENTGATE_URL:-http://localhost:8080}
AUDITOR="auditor:${AGENTGATE_AUDITOR_PASSWORD:-auditor-dev-password}"
OUT=${OUT:-evidence/raw/qa3.txt}
mkdir -p "$(dirname "$OUT")"
json() { python3 -c "import json,sys; d=json.load(sys.stdin); print(eval(sys.argv[1]))" "$1"; }
psql_exec() { docker compose exec -T postgres psql -U agentgate -d agentgate -At -c "$1"; }

{
echo "== QA3 run $(date -Iseconds)"
LATEST=$(curl -fsS -u "$AUDITOR" "$BASE/api/admin/audit?size=1" | json 'd["items"][0]["seq"]')
echo "Latest audit record: #$LATEST"

START=$(date +%s%N)
curl -fsS -u "$AUDITOR" "$BASE/api/admin/audit/$LATEST/explain" | json 'd["summary"]'
END=$(date +%s%N)
echo "Explanation retrieved in $(( (END - START) / 1000000 )) ms (target: an auditor answers in under 1 minute)"

echo "-- verify before tampering"
curl -fsS -u "$AUDITOR" "$BASE/api/admin/audit/verify"; echo

TARGET=$(( LATEST > 3 ? LATEST - 2 : 1 ))
ORIGINAL=$(psql_exec "select arguments from audit_log where seq = $TARGET")
echo "-- tampering with row #$TARGET (changing its arguments)"
psql_exec "update audit_log set arguments = '{\"amount\":1}' where seq = $TARGET" >/dev/null

echo "-- verify after tampering"
REPORT=$(curl -fsS -u "$AUDITOR" "$BASE/api/admin/audit/verify")
echo "$REPORT"
VALID=$(echo "$REPORT" | json 'd["valid"]')
BAD=$(echo "$REPORT" | json 'd["firstBadSeq"]')

echo "-- restoring row #$TARGET"
docker compose exec -T postgres psql -U agentgate -d agentgate -v orig="$ORIGINAL" \
  -c "update audit_log set arguments = :'orig' where seq = $TARGET" >/dev/null
curl -fsS -u "$AUDITOR" "$BASE/api/admin/audit/verify"; echo

if [ "$VALID" = "False" ] && [ "$BAD" = "$TARGET" ]; then
  echo "QA3 PASS: tampering with row #$TARGET was detected"
  RESULT=0
else
  echo "QA3 FAIL: tampering was not detected correctly (valid=$VALID firstBadSeq=$BAD)"
  RESULT=1
fi
exit $RESULT
} 2>&1 | tee "$OUT"
exit "${PIPESTATUS[0]}"
