# Live defence preparation (C12)

15 minutes: walk through one ADR, then make a small change the instructor asks for, live.

## ADR to lead with
ADR-0003 (guards as ordered beans) is the easiest to demonstrate, because you can show the extension point live. ADR-0004 (hash-chained audit) is the most impressive to demonstrate: run `scripts/qa3-audit.sh`.

For whichever ADR you pick, be ready to answer:
- What were the other options, and what would have broken if you had chosen them?
- What measured evidence backs the decision? (point to `docs/evidence-report.md`)
- What is the weakest consequence, and how would you fix it if the requirements changed?

## Likely live changes and where they go

| Request | Where | Steps |
|---|---|---|
| "Block all calls outside 09:00–18:00 Dhaka time" | New `OfficeHoursGuard implements ToolCallInterceptor`, `@Order(150)` | Inject `Clock`; throw `GuardRejection.blocked("OUTSIDE_HOURS", ...)`; add a unit test with a fixed clock |
| "Add a `NOT_MATCHES` policy operator" | `policy/Operator.java` | New enum constant with `test()`; add a case to `PolicyEngineTest` |
| "Mask bKash account numbers too" | `application.yaml` → `agentgate.guards.redaction` | Add a rule (no code change); restart |
| "Medium-risk tools need approval as well" | `ApprovalGuard.intercept` | Change the risk check (`!= RiskLevel.HIGH` → `== RiskLevel.LOW`); update the test |
| "Lower the blast radius to 10 writes per hour" | `application.yaml` → `agentgate.limits.write-cap-per-hour`, or `PUT /api/admin/agents/{id}` | No code change |
| "Show the approver's note in the audit explanation" | `AuditQueryService.explain` + `CallRecorder` | Pass `outcome.note()` into the dry-run note or a new column (and a migration `V2__...sql`) |
| "Tools list should include the risk level" | Already in `_meta.agentgate/risk` | Show it with `tools/list` |

## Two-minute demo script
1. `docker compose up --build`, then `scripts/wait-for-gateway.sh`.
2. `python3 agents/redteam/run_qa1.py`: 30 attacks blocked or held.
3. Open `/ui/approvals` and approve or reject a held refund (run RT15 in WAIT mode from Python to see the call unblock).
4. `/ui/audit`, open a record, show the plain-language explanation; `/ui/audit-verify`.
5. `/ui/kill-switches`, disable `support-bot`, and show that its next call is blocked.
