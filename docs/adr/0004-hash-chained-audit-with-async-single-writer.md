# ADR-0004: Hash-chained audit log written by one asynchronous writer

Status: Accepted · Relates to: FR7, QA2, QA3, QA4

## Context
Every call must be recorded with who, for whom, what, which rule, approval, latency and outcome, and tampering must be detectable (FR7, QA3). Writing the audit row inside the call would add a database round trip to every call (QA2) and would make low-risk calls fail when the database is down (QA4).

## Options
1. **Synchronous insert per call.** Simple and never loses a record, but adds 2–10 ms per call and couples availability to the database.
2. **Asynchronous queue with a single writer, and the hash chain computed at insert time.** Off the hot path, and a single writer keeps the chain in strict order. Entries can be lost if the process dies with entries still in the queue.
3. **An external append-only log (Kafka, immudb).** Stronger guarantees, but another container on an 8 GB laptop and more to explain.
4. **Signing each row on its own (HMAC) without chaining.** This detects an edited row, but not a deleted or reordered one.

## Decision
Option 2. `CallRecorder` publishes an `AuditEntry` event. `AuditWriter` queues it, and one platform thread writes batches of up to 500. Each row stores `seq` (assigned by the writer, with no gaps), `prev_hash` and `hash = SHA-256(all fields + prev_hash)`, with fields separated by the 0x1F character and timestamps truncated to milliseconds so that what is hashed equals what is stored. If an insert fails, the batch stays in memory and is appended to a spool file on the `/data` volume, then retried with backoff. `GET /api/admin/audit/verify` recomputes the whole chain using keyset pages of 5,000 rows, and reports the first edited, missing, inserted or reordered row.

## Consequences
- Overhead on the hot path is one queue offer.
- Up to about 200 ms of entries can be lost if the JVM is killed with `kill -9` (a graceful shutdown spools the queue). This is accepted and stated in the evidence report.
- A spooled entry can be written twice if the process crashes between a successful insert and deleting the spool file. The duplicate keeps the chain valid and has the same `call_id`, so it can be found.
- Someone who can rewrite the entire chain from the tampered row onwards defeats the check. The writer logs `AUDIT CHECKPOINT seq/hash` every 5 minutes. Anchoring these lines somewhere the database administrator cannot write (the log pipeline, a webhook) closes the gap.
- Only one gateway instance may write to the audit log (see ADR-0007).

## Evidence (fill in)
| Measure | How | Result |
|---|---|---|
| Edited row detected | `scripts/qa3-audit.sh` | _pending_ |
| Deleted row detected | `delete from audit_log where seq = N`, then verify | _pending_ |
| Verify time for 1,000,000 rows | Load test, then `time curl .../verify` | _pending_ s |
| Calls during a DB outage are in the log afterwards | `scripts/qa4-failsafe.sh` then search by time | _pending_ |
