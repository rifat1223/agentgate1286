# ADR-0001: Spring MVC on virtual threads, not WebFlux

Status: Accepted · Relates to: FR4, QA2

## Context
Every tool call is a chain of blocking steps: JWT check, in-memory policy and limit checks, an HTTP call to the downstream tool, and for high-risk tools a wait of up to 120 seconds for a human. At 100 calls per second, with some calls waiting for approval, a thread-per-request model on platform threads would need hundreds of threads parked in approval waits. The team also knows imperative Spring better than Reactor.

## Options
1. **Spring MVC on platform threads.** Simple, but a held call pins a platform thread for up to two minutes, so Tomcat's default pool of 200 threads would run out after 200 concurrent approvals.
2. **Spring WebFlux.** Non-blocking end to end, so an approval wait costs nothing. But every library in the path (JPA, JDBC, Resilience4j decorators) has to be reactive or wrapped, the stack traces are harder to read, and the code is harder to defend.
3. **Spring MVC on virtual threads** (`spring.threads.virtual.enabled=true`). Blocking code stays simple, and a blocked virtual thread releases its carrier thread, so thousands of approval waits are cheap.

## Decision
Option 3. Tomcat, `@Scheduled` tasks and our executors (webhooks, deferred approvals) all run on virtual threads. WAIT-mode approvals hold the agent's HTTP request open on a virtual thread. ASYNC mode is there for clients with short HTTP timeouts.

## Consequences
- The code is plain blocking Java and easy to read in the live defence.
- `synchronized` blocks that do I/O would pin carrier threads. There are none on the hot path: the synchronized sections in TokenBucket and SlidingWindowCounter do arithmetic only.
- The JDBC pool (20 connections) caps concurrent database work, not the thread count. Tool calls touch the database only through the asynchronous audit writer, so this cap does not affect QA2.

## Evidence (fill in from `evidence/raw`)
| Measure | How | Result |
|---|---|---|
| Gateway overhead p95 at 100 calls/s | `load/qa2-overhead.js` | _pending_ ms |
| 300 concurrent WAIT-mode approvals do not starve other calls | Run 300 async held calls, then QA2 at the same time | _pending_ |
| JVM threads while 300 approvals wait | `GET /actuator/metrics/jvm.threads.live` | _pending_ |
