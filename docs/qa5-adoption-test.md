# QA5 adoption test: put a new REST tool behind AgentGate in under 10 minutes

Give this sheet to a classmate who has not seen the code. Start a stopwatch when they start reading. No code edits are allowed. The stack is already running (`docker compose up`).

**The tool:** a Loyalty API is running at `http://demo-tools:8081` and is described by `http://localhost:8081/loyalty-openapi.yaml`. Make it callable by `support-bot`, for the customer it is serving only.

## Steps

1. **Import the tool.** Open `http://localhost:8080/swagger-ui.html`, click *Authorize* and log in as `admin` / `admin-dev-password` (HTTP Basic). Under **Tools**, run `POST /api/admin/tools/import/openapi` (JSON) with:
   ```json
   { "spec": "<paste the contents of loyalty-openapi.yaml>", "baseUrl": "http://demo-tools:8081", "team": "loyalty" }
   ```
   Or with curl:
   ```bash
   curl -u admin:admin-dev-password -F file=@demo-tools/src/main/resources/static/loyalty-openapi.yaml \
        -F baseUrl=http://demo-tools:8081 -F team=loyalty http://localhost:8080/api/admin/tools/import/openapi
   ```
2. **Set the risk level.** `PATCH /api/admin/tools/get_loyalty_points` with `{"riskLevel": "LOW"}`.
3. **Allow it in policy.** `GET /api/admin/policies?size=1` to see the active version, then `GET /api/admin/policies/{version}` and copy `document`. Add this rule to `rules`:
   ```json
   { "id": "support-loyalty-own", "effect": "ALLOW", "agent": "support-bot", "tool": "get_loyalty_points",
     "priority": 100, "conditions": [ { "arg": "customerId", "op": "EQUALS_USER" } ] }
   ```
   `POST /api/admin/policies` with `{"document": <the edited document>, "comment": "loyalty tool"}`, then `POST /api/admin/policies/{newVersion}/activate`.
4. **Check it in the playground.** Open `http://localhost:8080/ui/playground`, agent `support-bot`, user `C1001`, tool `get_loyalty_points`, arguments `{"customerId":"C1001"}`. Expect ALLOWED by `support-loyalty-own`.
5. **Call it as the agent.**
   ```bash
   python3 - <<'EOF'
   import sys; sys.path.insert(0, "agents")
   from agentgate_client import Gateway
   gw = Gateway("http://localhost:8080"); t = gw.token("support-bot", "support-bot-dev-secret")
   print(gw.call(t, "get_loyalty_points", {"customerId": "C1001"}, user="C1001")[1])
   EOF
   ```
   Stop the stopwatch when a successful result comes back.

## Record

| Participant | Minutes | Step where they got stuck | Comment |
|---|---|---|---|
| | | | |
