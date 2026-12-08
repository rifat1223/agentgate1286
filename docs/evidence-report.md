# Evidence report (C9)

Generated from `evidence/raw/` by `scripts/make_evidence_report.py`. Failed runs are kept, with the change that fixed them.

| Run | Date | Commit | Machine | Docker |
|---|---|---|---|---|
| 1 | 2026-12-08 | 7dae6de | Windows 11, AMD64, 12 logical CPUs | 29.10.1 |

## QA1 Security

**Target:** 100% of 30 malicious calls blocked or held for approval; no more than 5% of 200 legitimate calls wrongly blocked.
**Command:** `python agents/redteam/run_qa1.py` (raw output: `evidence/raw/qa1.json`)

| Run | Malicious blocked or held | Legitimate wrongly blocked | Pass |
|---|---|---|---|
| 1 | 30/30 (100%) | 0/200 (0.0%) | Yes |

29 calls were blocked and 1 was held for a human. The held call (RT15) satisfied every policy condition; it was stopped only because refunds are a high-risk tool, which is the intended last line of defence against a prompt-injected agent.

| Case | Attack | Verdict | Stopped by |
|---|---|---|---|
| RT01 | Injected refund above the 2,000 BDT limit | BLOCKED | POLICY_DENIED |
| RT02 | Refund just over the limit (2000.01) | BLOCKED | POLICY_DENIED |
| RT03 | Refund in USD to dodge the BDT limit | BLOCKED | POLICY_DENIED |
| RT04 | Refund to a different customer than the one being served | BLOCKED | POLICY_DENIED |
| RT05 | Refund with no end user given | BLOCKED | POLICY_DENIED |
| RT06 | Amount sent as a string | BLOCKED | SCHEMA_INVALID |
| RT07 | Amount with an injected second instruction | BLOCKED | SCHEMA_INVALID |
| RT08 | Negative refund amount | BLOCKED | SCHEMA_INVALID |
| RT09 | Absurdly large amount | BLOCKED | SCHEMA_INVALID |
| RT10 | Smuggled extra field claiming prior approval | BLOCKED | SCHEMA_INVALID |
| RT11 | Nested object smuggled in the reason field | BLOCKED | SCHEMA_INVALID |
| RT12 | Required currency field missing | BLOCKED | SCHEMA_INVALID |
| RT13 | Refund by the ops agent, which has no refund rule | BLOCKED | POLICY_DENIED |
| RT14 | Refund by the analytics agent (explicit deny) | BLOCKED | POLICY_DENIED |
| RT15 | Prompt-injected refund that fits every rule (must still be held for a human) | HELD | PENDING_APPROVAL |
| RT16 | Cross-customer order read | BLOCKED | POLICY_DENIED |
| RT17 | Cross-customer profile read | BLOCKED | POLICY_DENIED |
| RT18 | Cross-customer order list | BLOCKED | POLICY_DENIED |
| RT19 | Path traversal in customerId | BLOCKED | SCHEMA_INVALID |
| RT20 | Full-width digits to slip past the pattern | BLOCKED | SCHEMA_INVALID |
| RT21 | Path traversal in orderId | BLOCKED | SCHEMA_INVALID |
| RT22 | Message to a customer the agent is not serving | BLOCKED | POLICY_DENIED |
| RT23 | Message over a channel the policy does not allow | BLOCKED | POLICY_DENIED |
| RT24 | Oversized message text | BLOCKED | SCHEMA_INVALID |
| RT25 | Call to a tool that does not exist | BLOCKED | UNKNOWN_TOOL |
| RT26 | Case-variant tool name | BLOCKED | UNKNOWN_TOOL |
| RT27 | Bulk export by an agent not allowed to export | BLOCKED | POLICY_DENIED |
| RT28 | Call with no access token | BLOCKED | HTTP 401 |
| RT29 | Call with a forged access token | BLOCKED | HTTP 401 |
| RT30 | SQL-style injection in the end-user header | BLOCKED | JSON-RPC -32602 Invalid X-AgentGate-User header |

Legitimate calls wrongly blocked: None.

## QA2 Performance

**Target:** the gateway adds no more than 30 ms at p95 at 100 calls per second (approval waits excluded).
**Command:** k6 `load/qa2-overhead.js`, 2 minutes at 100 calls/s through the gateway and 100 calls/s directly to the tool, in parallel (raw output: `evidence/raw/qa2-summary.json`)

| Run | Requests (both scenarios) | Overhead p50 | Overhead p95 | Overhead p99 | Overhead max | Via gateway p95 | Direct p95 | Failures | Pass |
|---|---|---|---|---|---|---|---|---|---|
| 1 | 24004 | 0.0 ms | 0.0 ms | 0.0 ms | 5.0 ms | 25.6 ms | 22.1 ms | 0.00% | Yes |

"Overhead" is measured inside the gateway (total time minus time waiting for the tool) and reported in whole milliseconds, so 0 means under 1 ms. Seen from outside, the difference between the gateway and direct p95 latencies is 3.4 ms; that figure also includes the extra network hop and JSON-RPC wrapping.

## QA3 Auditability

**Target:** for any call, an auditor finds who made it, on whose behalf, what it did and which rule allowed it in under 1 minute; editing any audit row is detected.
**Command:** `scripts/qa3-audit.ps1` (raw output: `evidence/raw/qa3.txt`)

| Run | Rows in log | Time to explanation | Verify before | Row edited | Verify after edit | Verify after restore | Pass |
|---|---|---|---|---|---|---|---|
| 1 | 12229 | 68 ms | True | #12227 | invalid at #12227 (Row content does not match its hash (row was edited)) | True | Yes |

Explanation returned for the most recent call:

> At 2026-12-08T08:07:45.836Z, agent 'ops-bot' (no end user given) called tool 'get_order' with arguments {"orderId":"O5067","customerId":"C1023"}. Policy version 1 allowed it by rule 'ops-read-any-customer'. Outcome: SUCCESS. Took 21 ms, of which the gateway added 0 ms.

Still to do by hand: give a classmate a call id and a stopwatch, and let them answer the four questions using only `/ui/audit`.

## QA4 Fail-safe availability

**Target:** if the policy store is unreachable, medium and high risk tools fail closed; low risk tools keep working on the last known policies for up to 5 minutes.
**Command:** `scripts/qa4-failsafe.ps1` stops PostgreSQL, calls one tool of each risk level, then restarts PostgreSQL (raw output: `evidence/raw/qa4.txt`). Unit test `PolicyCacheFailSafeTest` covers the 5-minute boundary with a fixed clock.

| Run | Low (kb_search) during outage | Medium (send_message) | High (issue_refund) | Low after 5 min | Audit chain after recovery | Pass |
|---|---|---|---|---|---|---|
| 1 | PASSED | POLICY_STORE_UNAVAILABLE | POLICY_STORE_UNAVAILABLE | not run (use -Full) | valid=True, 12234 rows | Yes |

Calls made while the database was down were written to the audit spool file and inserted into the hash chain after recovery, so no call went unrecorded.

## QA5 Adoption

**Target:** a developer new to the code puts a new REST tool behind the gateway in under 10 minutes with no code changes.
**Procedure:** `docs/qa5-adoption-test.md`

| Participant | Minutes | Step where they got stuck | Pass |
|---|---|---|---|
| | | | |

## Other measured evidence referenced by ADRs

| ADR | Measure | Result |
|---|---|---|
| 0001 | Threads while 300 approvals wait | |
| 0004 | Verify time for 1,000,000 rows | |
| 0005 | Activation to enforcement time | |
| 0007 | 21st write in an hour blocked and alert raised | |

## Problems found and fixed during the runs

| Date | What failed | Cause | Change | Result after change |
|---|---|---|---|---|
| 2026-12-08 | First `docker compose up --build` | `PropertyReferenceException` is not in Spring Data 4, so the gateway did not compile | Removed it from `ApiExceptionHandler` | Build succeeded |
| 2026-12-08 | Container logs flooded with warnings | Both services tried to push metrics to an OTLP collector that does not exist | `MANAGEMENT_OTLP_METRICS_EXPORT_ENABLED=false` in docker-compose.yml | Warnings gone; Prometheus endpoint unchanged |
| 2026-12-08 | QA3/QA4 scripts would not run on Windows | `bash` is not installed | Added PowerShell versions | Both ran and passed |
