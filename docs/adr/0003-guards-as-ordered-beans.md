# ADR-0003: Guards as ordered, pluggable beans in a chain; packages as modules

Status: Accepted · Relates to: FR3–FR6, FR8, FR10, QA4, QA5, C6

## Context
A tool call must pass about eight independent checks, and the mid-project change request will very likely add another (for example "block calls outside office hours" or "require a reason for writes"). The checks should be easy to test one at a time, and adding one should not mean editing the others.

## Options
1. **One service method with if-statements.** Simple at first, but every new rule edits the same method, and ordering mistakes are invisible.
2. **Servlet filters / Spring `HandlerInterceptor`s.** These run per HTTP request, not per tool call. A JSON-RPC body has to be parsed before any rule can see the tool name and arguments, and async approvals continue outside the HTTP request.
3. **Our own `ToolCallInterceptor` chain** (Chain of Responsibility). Each guard is a Spring bean with `@Order`. A guard can stop the call (throw `GuardRejection`), pass it on (`chain.proceed`) or wrap the result (Decorator style: redaction, truncation).

## Decision
Option 3. The pipeline gets `List<ToolCallInterceptor>` from Spring, already sorted by `@Order`, and appends `DownstreamCall` at the end. The order and the reason for it are written down in `docs/architecture/c4.md`. Package-per-module layout (`policy`, `approval`, `audit`, ...) with no cycles, where repositories are only used inside their own module and guards live only in `pipeline`, is enforced by `ArchitectureTest` (C6).

## Consequences
- A new guard is one new class plus a test, with no edits to other guards: measured as part of C10.
- Each guard depends only on its module's service, so guards are unit-testable with mocks (`ToolCallPipelineTest`).
- The order is a global contract: getting @Order numbers wrong (for example limits before policy) changes behaviour. The numbers are spaced by 100 and documented, and the integration test covers the important interactions.
- JSON Schema validation is written in-house (`SchemaValidator`, about 150 lines) instead of pulling in networknt, which depends on Jackson 2 while Boot 4 uses Jackson 3. The subset is documented in the class.

## Evidence (fill in)
| Measure | How | Result |
|---|---|---|
| Files touched in core code for the checkpoint change request | `git diff --stat` for the change-request commit (C10) | _pending_ |
| ArchUnit rules pass | `mvn test -Dtest=ArchitectureTest` | _pending_ |
