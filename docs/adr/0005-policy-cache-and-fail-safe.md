# ADR-0005: In-memory policy cache with risk-based fail-safe; versions and shadow mode in the database

Status: Accepted · Relates to: FR3, FR9, QA2, QA4

## Context
Policies must take effect within 10 seconds without a restart, be versioned, support a dry-run mode, and keep working in a defined way when the policy store is unreachable: medium and high risk fail closed, low risk keeps working on the last known policies for up to 5 minutes (QA4). A database read per call would also hurt QA2.

## Options
1. **Read policies per call.** Always fresh, but adds a database round trip to every call and fails every call when the database is down.
2. **Cache with a TTL and lazy reload.** Fewer reads, but staleness is unpredictable and the first call after expiry is slow.
3. **Cache refreshed in the background every 5 s, plus an immediate reload after an activation commits** (`@TransactionalEventListener`). The cache remembers whether the last refresh succeeded and when the last good copy was loaded.
4. **An external policy engine (OPA).** Powerful, but a second language (Rego) and another container.

## Decision
Option 3. `PolicyCache` holds the active snapshot and, optionally, a SHADOW snapshot (the dry-run version). `decide()` applies the fail-safe rules when the store is unreachable. Rules are a small JSON DSL (agent and tool globs, conditions with operators such as `LTE`, `IN`, `MATCHES` and `EQUALS_USER`, and priorities) evaluated by the pure `PolicyEngine`, which has no Spring dependency, a property ArchUnit enforces. The engine is called through a custom Spring Security `AuthorizationManager<PolicyRequest>`, which also checks that the token subject is the calling agent. Dry run is supported at two levels: a whole version in SHADOW status, or single rules with `"dryRun": true`. Both record `WOULD_BLOCK` / `dry-run rules matched` in the audit log without blocking.

## Consequences
- An activation takes effect at once on this instance and within 5 s anywhere else.
- **Sensitivity point:** an outage is noticed at the next refresh, so for up to one refresh interval plus the 2 s connection timeout, medium and high risk calls are still decided on the cached policy. High-risk calls still need a human (the approval write fails, so they fail anyway). Shortening the interval narrows this window at the cost of more database reads.
- Deny is the default. A broken document is rejected by `PolicyDocument.validate()` before it can be stored. A partial unique index allows only one ACTIVE and one SHADOW version.

## Evidence (fill in)
| Measure | How | Result |
|---|---|---|
| Activation to enforcement time | Activate a version that denies a tool; poll every 100 ms until a call is denied | _pending_ s (target ≤ 10) |
| QA4 behaviour | `PolicyCacheFailSafeTest` + `scripts/qa4-failsafe.sh --full` | _pending_ |
| Policy evaluation cost | Micro-benchmark `PolicyEngine.evaluate` with 50 rules | _pending_ µs |
