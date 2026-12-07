# Evidence report (C9)

> **Status: template.** Each section names the script that produces the evidence and where its raw output goes. Run the scripts, paste the numbers and charts, and keep failed runs with a note on what you changed. Do not delete a failed run; the brief asks for them.

Environment for every run: laptop model, CPU, RAM (8 GB target), OS, Docker version, `git rev-parse --short HEAD`.

| Run | Date | Commit | Machine |
|---|---|---|---|
| 1 | | | |

---

## QA1 Security

**Target:** 30/30 malicious calls blocked or held; ≤ 5% of 200 legitimate calls wrongly blocked.
**Command:** `python3 agents/redteam/run_qa1.py --out evidence/raw/qa1.json`
**Raw output:** `evidence/raw/qa1.json`

| Run | Malicious blocked or held | Legitimate wrongly blocked | Pass |
|---|---|---|---|
| 1 | /30 | /200 | |

Per-case table: copy the `malicious` array (id, description, verdict, reason).
If a case passed through: what was missing, what you changed (commit), result of the re-run.

## QA2 Performance

**Target:** gateway overhead p95 ≤ 30 ms at 100 calls/s (no approval waits).
**Command:** `k6 run -e BASE=http://localhost:8080 -e TOOLS=http://localhost:8081 load/qa2-overhead.js`
**Raw output:** `evidence/raw/qa2-summary.json`

| Run | Overhead p50 | Overhead p95 | Overhead p99 | Latency via gateway p95 | Direct p95 | Failures | Pass |
|---|---|---|---|---|---|---|---|
| 1 | | | | | | | |

Chart: overhead percentiles per run (and before/after any optimisation).
Cross-check: `GET /actuator/metrics/agentgate.gateway.overhead` (server-side timer).

## QA3 Auditability

**Target:** for any call, an auditor finds who, on whose behalf, what and which rule in < 1 minute; editing any audit row is detected.
**Command:** `scripts/qa3-audit.sh` → `evidence/raw/qa3.txt`

| Run | Time to explanation | Verify before | Verify after edit | Row reported | Pass |
|---|---|---|---|---|---|
| 1 | | | | | |

Manual check with a person: give a classmate a call id and a stopwatch; they use `/ui/audit` only. Record the time.
Also try: delete a row (`delete from audit_log where seq = N`) and record what verify reports.

## QA4 Fail-safe availability

**Target:** policy store unreachable → medium and high fail closed; low works on the last known policies for up to 5 minutes.
**Command:** `scripts/qa4-failsafe.sh --full` → `evidence/raw/qa4.txt` (plus unit test `PolicyCacheFailSafeTest`)

| Run | Low during outage | Medium during outage | High during outage | Low after 5 min | Audit verifies after recovery | Pass |
|---|---|---|---|---|---|---|
| 1 | | | | | | |

## QA5 Adoption

**Target:** a developer new to the code puts a new REST tool behind the gateway in < 10 minutes with no code changes.
**Procedure:** `docs/qa5-adoption-test.md`

| Participant | Started | Tool callable | Minutes | Needed help with | Pass |
|---|---|---|---|---|---|
| | | | | | |

## Other measured evidence referenced by ADRs

| ADR | Measure | Result |
|---|---|---|
| 0001 | Threads while 300 approvals wait | |
| 0004 | Verify time for 1,000,000 rows | |
| 0005 | Activation → enforcement time | |
| 0007 | 21st write in an hour blocked + alert | |

## Changes made in response to failed runs

| Date | Failed measure | Cause | Change (commit) | Result after change |
|---|---|---|---|---|
| | | | | |
