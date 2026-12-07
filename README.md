# AgentGate: a governance gateway for AI agents' tool calls

CSE 444 Software Architecture and Design Patterns, Project 1.

AgentGate is the single front door between AI agents and the tools they call through the Model Context Protocol (MCP). Every tool call is authenticated, checked against versioned policy, held for a human when the tool is high-risk, validated, cleaned of personal data, rate-limited and recorded in a tamper-evident audit log.

```
agent --MCP+JWT--> [ kill switch > health > schema > policy > limits > approval > size > redaction ] --> REST API / MCP server
                                                          |
                                         hash-chained audit log (every call)
```

## Run it (one command)

Requirements: Docker with Compose, and 8 GB RAM. Optionally Python 3 and k6 for the QA scripts.

```bash
docker compose up --build
```

This starts PostgreSQL, the gateway (`:8080`), the demo downstream tools (`:8081`) and Jaeger (`:16686`). On first start the `demo` profile registers three agents, imports the demo tools from their OpenAPI file and MCP server, and activates `gateway/src/main/resources/policies/demo-policy.json`. Wait for it with `scripts/wait-for-gateway.sh`.

| What | Where | Login |
|---|---|---|
| Web pages (approvals, audit, kill switch, playground) | http://localhost:8080/ui | `admin` / `admin-dev-password` (also `approver`, `auditor`) |
| API docs (Swagger UI) | http://localhost:8080/swagger-ui.html | Basic auth as above |
| MCP endpoint | `POST http://localhost:8080/mcp` | Bearer token from `/oauth2/token` |
| Traces | http://localhost:16686 | |

Dev passwords and agent secrets come from environment variables with dev defaults in `docker-compose.yml`; copy `.env.example` to `.env` to change them. No secret is stored in the application code or configuration (C2).

### First calls

```bash
TOKEN=$(curl -s -d grant_type=client_credentials -d client_id=support-bot \
  -d client_secret=support-bot-dev-secret http://localhost:8080/oauth2/token | python3 -c 'import json,sys;print(json.load(sys.stdin)["access_token"])')

# What can support-bot see?
curl -s http://localhost:8080/mcp -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'

# Its own customer's order (allowed; e-mail, phone and NID are redacted for this LOW-clearance agent)
curl -s http://localhost:8080/mcp -H "Authorization: Bearer $TOKEN" -H 'X-AgentGate-User: C1001' \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"get_order","arguments":{"orderId":"O5001","customerId":"C1001"}}}'

# A refund: held for approval. Approve it at http://localhost:8080/ui/approvals and this call returns.
curl -s http://localhost:8080/mcp -H "Authorization: Bearer $TOKEN" -H 'X-AgentGate-User: C1001' \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"issue_refund","arguments":{"orderId":"O5001","customerId":"C1001","amount":1500,"currency":"BDT","reason":"damaged"}}}'
```

Add `-H 'X-AgentGate-Approval-Mode: async'` to get `PENDING_APPROVAL` straight away and poll `GET /api/agent/approvals/{id}` instead.

## Where each requirement is implemented

| Requirement | Implementation |
|---|---|
| FR1 Tool registry, OpenAPI import, one MCP endpoint | `registry/` (`ToolService`, `OpenApiImporter`), `downstream/McpToolAdapter` (discovery), `mcp/McpEndpoint` |
| FR2 Agent identity (client credentials) + end user | `identity/` (`TokenController`, `TokenService`, `JwtKeyConfig`), header `X-AgentGate-User` |
| FR3 Policies: default deny, versioned, ≤ 10 s, dry run | `policy/` (`PolicyEngine`, `PolicyCache`, `PolicyService`, `PolicyAuthorizationConfig`) |
| FR4 Human approval (web page + webhook, edit, timeout) | `approval/`, `pipeline/ApprovalGuard`, `/ui/approvals` |
| FR5 Schema validation, redaction by clearance, size cut | `guard/SchemaValidator`, `guard/Redactor`, `pipeline/SchemaGuard`, `RedactionGuard`, `SizeLimitGuard` |
| FR6 Rate limits, quotas, blast-radius cap, alerts | `limits/LimitService`, `alert/AlertService`, `pipeline/LimitsGuard` |
| FR7 Hash-chained audit, search, export | `audit/` (`AuditWriter`, `AuditHasher`, `AuditQueryService`), `/ui/audit` |
| FR8 Kill switch | `killswitch/`, `pipeline/KillSwitchGuard`, approval cancellation in `ApprovalService.onKillSwitch` |
| FR9 Policy playground | `POST /api/admin/policies/playground`, `/ui/playground` |
| FR10 Timeouts and circuit breakers, hide failing tools | `health/ToolHealth`, `downstream/RestClients`, `pipeline/ToolHealthGuard`, `ToolCallService.visibleTools` |

| Common requirement | Artifact |
|---|---|
| C1 Stack, one command | Java 21, Spring Boot 4.0.9, Maven, `docker-compose.yml` |
| C2 Configuration | `AgentGateProperties` (typed, validated), profiles `docker`/`demo`, `.env.example` |
| C3 API quality | springdoc (`/swagger-ui.html`), Spring Security on every endpoint, Bean Validation, RFC 9457 (`admin/ApiExceptionHandler`), `PageResponse` on every list |
| C4 Observability | Actuator health/readiness, Micrometer metrics (`agentgate.*`), OpenTelemetry tracing to Jaeger, ECS JSON logs with trace id |
| C5 Tests | Unit tests, `McpEndpointWebMvcTest` (slice), `GatewayIT` (Testcontainers), QA scripts, `.github/workflows/ci.yml` |
| C6 Architecture rules | `gateway/src/test/.../architecture/ArchitectureTest.java` |
| C7 Documentation | `docs/architecture/c4.md`, `docs/adr/` (7 ADRs), `docs/architecture/utility-tree.md` |
| C8 Pattern table | `docs/patterns.md` |
| C9 Evidence report | `docs/evidence-report.md` (template, fill from `evidence/raw/`) |
| C10 Change request | `docs/change-request.md` |
| C11 Process evidence | git history, `docs/ai-usage-log.md` |
| C12 Live defence | `docs/defence-guide.md` |

## Quality-attribute measures

| QA | Command | Output |
|---|---|---|
| QA1 Security | `python3 agents/redteam/run_qa1.py` | `evidence/raw/qa1.json` |
| QA2 Performance | `k6 run load/qa2-overhead.js` (or the Docker command in CI) | `evidence/raw/qa2-summary.json` |
| QA3 Auditability | `scripts/qa3-audit.sh` | `evidence/raw/qa3.txt` |
| QA4 Fail-safe | `scripts/qa4-failsafe.sh [--full]` | `evidence/raw/qa4.txt` |
| QA5 Adoption | `docs/qa5-adoption-test.md` (with a classmate and a stopwatch) | evidence report |

## Build and test

```bash
mvn verify          # unit + slice + ArchUnit (surefire) and GatewayIT with Testcontainers (failsafe; needs Docker)
```

### Check these first on your first build
The code was written against Spring Boot 4.0 APIs without being compiled (the generating environment could not reach Maven Central). The framework-free core (policy engine, schema validator, redactor, limits, audit hashing, approval state machine, OpenAPI import) was compiled and exercised. If the first `mvn verify` fails, these are the most likely places, and each fix is one line:
- **Starter names** in `gateway/pom.xml`: `spring-boot-starter-webmvc`, `-restclient`, `-flyway`, `-opentelemetry`, `-webmvc-test`.
- **Test annotation package** in `McpEndpointWebMvcTest`: `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest`.
- **Testcontainers 2 class** in `GatewayIT`: `org.testcontainers.postgresql.PostgreSQLContainer`.
- **Spring Security 7** `AuthorizationManager`: `PolicyAuthorizationConfig` uses a lambda on purpose so it fits whichever single abstract method the interface has.

Record whatever you fix in `docs/ai-usage-log.md`.

## Repository layout

```
gateway/      the product (Spring Boot)        demo-tools/  downstream test double (REST + MCP)
agents/       scripted MCP clients, red team   load/        k6 load test (QA2)
scripts/      QA3, QA4, readiness              docs/        C4, ADRs, ATAM, patterns, evidence, logs
```

## Policy rules in brief

```json
{ "id": "support-refund-up-to-2000-bdt", "effect": "ALLOW", "agent": "support-bot", "tool": "issue_refund",
  "priority": 100, "dryRun": false,
  "conditions": [ {"arg": "customerId", "op": "EQUALS_USER"}, {"arg": "currency", "op": "EQ", "value": "BDT"},
                  {"arg": "amount", "op": "LTE", "value": 2000} ] }
```

Rules are tried by `priority` (lowest first, then file order); the first matching non-dry-run rule decides; no match means deny. `agent` and `tool` accept `*` globs. Operators: `EQ NE LT LTE GT GTE IN NOT_IN MATCHES EQUALS_USER PRESENT ABSENT`; `value` may be `${user}` or `${agent}`. A whole version can run in dry-run (shadow) mode with `POST /api/admin/policies/{v}/shadow`.
