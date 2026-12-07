# ADR-0007: In-memory rate limits and quotas on a single gateway instance

Status: Accepted · Relates to: FR6, QA2, QA4

## Context
FR6 needs per-agent and per-tool rate limits, daily quotas and a blast-radius cap on write calls (for example 20 per hour per agent). Multi-region deployment is out of scope, and the system must run on one laptop.

## Options
1. **Redis counters** (`INCR` + expiry, or a Lua token bucket). Shared across instances and survive restarts, but add a network hop to every call and another dependency that can fail (what happens to limits when Redis is down?).
2. **Database counters.** Shared, but a write per call is exactly what QA2 cannot afford.
3. **In-memory token buckets, daily counters and an hourly sliding window** in the gateway process.

## Decision
Option 3 (`LimitService`). Limits come from per-agent and per-tool overrides or from configuration defaults. A breach blocks the call and raises an alert (log, metric, stored row and webhook, de-duplicated per minute). Limits are checked after the policy decision, so denied calls do not use up quota.

## Consequences
- Close to zero overhead, and limits keep working when the database is down.
- Counters reset when the process restarts: an agent could get a fresh blast-radius allowance by causing a restart, which it cannot do from the MCP endpoint.
- Only one gateway instance is supported. The same assumption is made by the audit single writer (ADR-0004) and the in-memory approval futures. Scaling out would need Redis for limits, a database sequence or advisory lock for the audit chain, and a shared notification channel for approvals. All three are known, bounded changes.

## Evidence (fill in)
| Measure | How | Result |
|---|---|---|
| Blast radius: the 21st write in an hour is blocked and an alert is raised | Send 21 `send_message` calls as an agent with the default cap | _pending_ |
| Limit check cost | Included in the QA2 overhead | _pending_ |
