# Mini-ATAM: utility tree, sensitivity points, trade-offs and risks

Priority is (importance to the business, difficulty for the architecture), each H/M/L.

## Utility tree

| Quality | Refinement | Scenario (source, stimulus, environment, response, measure) | Priority | Architectural approach |
|---|---|---|---|---|
| Security | Malicious calls | **S1.** A prompt-injected support bot sends 30 crafted calls (over-limit refunds, cross-customer reads, smuggled arguments) during normal operation; 100% are blocked or held, and ≤ 5% of 200 legitimate calls are wrongly blocked. | (H, H) | Default-deny policy engine, closed input schemas, `EQUALS_USER` binding to the end user, HIGH risk always held (ADR-0003, ADR-0005) |
| Security | Data exposure | **S2.** A LOW-clearance agent reads an order whose response contains an e-mail address, a Bangladeshi phone number and an NID; none of them reach the agent, and none appear in the audit log. | (H, M) | RedactionGuard by clearance; audit arguments redacted at the lowest clearance |
| Performance | Latency | **S3.** 100 calls/s of a low-risk tool under normal load; the gateway adds ≤ 30 ms at p95. | (H, M) | In-memory caches for agents, tools, policies and kill switches; asynchronous audit; virtual threads (ADR-0001, 0004, 0007) |
| Auditability | Investigation | **S4.** An auditor is asked about one refund; within 1 minute they find who called, for whom, what was done and which rule allowed it. | (H, L) | `/audit/{seq}/explain`, audit search by agent, user, tool or call id |
| Auditability | Tamper evidence | **S5.** An insider edits one audit row in PostgreSQL; the verify command reports the row number. | (H, M) | SHA-256 hash chain with gap-free `seq` (ADR-0004) |
| Availability | Store outage | **S6.** PostgreSQL stops at peak time; medium and high risk tools fail closed within one refresh interval, low risk tools keep working for 5 minutes, and no call goes unaudited. | (H, H) | Policy cache with fail-safe; caches keep the last good copy; audit spool (ADR-0005, ADR-0004) |
| Availability | Downstream failure | **S7.** The refund service starts returning 503; after 5 failed calls its circuit opens, the tool disappears from `tools/list`, and calls fail in < 5 ms until it recovers. | (M, M) | Resilience4j breaker per tool, automatic half-open (FR10) |
| Modifiability | New tool | **S8.** A classmate who has never seen the code puts a new REST tool behind the gateway (import, risk level, policy rule) in < 10 minutes with no code change. | (H, L) | OpenAPI import, policy JSON, Swagger UI (QA5) |
| Modifiability | New rule type | **S9.** The instructor's change request adds a new check; it is a new guard bean with no edits to existing guards. | (M, M) | Ordered interceptor chain (ADR-0003) |
| Operability | Emergency stop | **S10.** An agent misbehaves; an admin disables it, and its next call and its pending approvals are stopped at once. | (H, L) | Kill switch updates the cache in the same request, and an event cancels approvals (FR8) |

## Sensitivity points

| ID | Decision | Sensitive quality | Why |
|---|---|---|---|
| SP1 | Policy refresh interval (5 s) and DB connection timeout (2 s) | Availability (S6), security | Until the next refresh notices an outage, medium-risk calls are still decided on cached policies; a shorter interval narrows that window but adds reads. |
| SP2 | Audit queue capacity (200,000) and batch size (500) | Auditability, performance | A larger batch lowers database load but widens the window of entries lost on `kill -9`. |
| SP3 | Approval timeout (120 s) | Usability, resource use | Longer timeouts hold more WAIT-mode requests open (cheap on virtual threads, but agent HTTP clients may give up earlier). |
| SP4 | Circuit breaker window (10 calls, 50%, 15 s open) | Availability (S7) | Too small and one slow burst hides a healthy tool; too large and a dead tool keeps eating timeouts. |
| SP5 | Order of guards | Security, performance | Schema before policy keeps rules type-safe; limits after policy avoid charging quota for denied calls; redaction before truncation avoids leaking half a value. |

## Trade-off points

| ID | Decision | Improves | Hurts |
|---|---|---|---|
| T1 | Asynchronous audit writer (ADR-0004) | Performance (S3), availability (S6) | Auditability: up to ~200 ms of entries can be lost on a hard crash |
| T2 | In-memory limits and audit single writer (ADR-0007) | Performance, availability | Scalability: one gateway instance only |
| T3 | Low-risk grace period on stale policies (ADR-0005) | Availability | Security: a policy tightened during the outage is not seen for up to 5 min |
| T4 | Closed schemas (additionalProperties=false on import) | Security (S1) | Modifiability: a tool that adds an optional field needs a re-import |
| T5 | End user from a header set by the agent runtime (ADR-0006) | Adoption (simple for developers) | Security: a compromised runtime can claim any user; mitigated by per-user policies and audit |

## Risks and non-risks

- **R1 (risk):** the hash chain does not stop someone rewriting the whole tail of the log. Mitigation: anchor the checkpoint log lines outside the database.
- **R2 (risk):** the hand-written MCP transport has no server-initiated notifications; agents that cache `tools/list` keep seeing a tool whose circuit has opened until they list again.
- **R3 (risk):** demo secrets have dev defaults in docker-compose.yml; anything beyond a laptop must use `.env` with real values.
- **N1 (non-risk):** the policy engine is pure and covered by unit tests, so rule semantics can be changed safely.
- **N2 (non-risk):** guard ordering and module boundaries are enforced by tests (`ToolCallPipelineTest`, `ArchitectureTest`).
