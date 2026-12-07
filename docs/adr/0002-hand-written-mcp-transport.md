# ADR-0002: A thin MCP endpoint of our own instead of the Spring AI MCP server starter

Status: Accepted · Relates to: FR1, FR3, FR10, QA2

## Context
FR1 says agents see all *permitted* tools through one MCP endpoint, so `tools/list` differs per agent (FR3) and changes when a tool's circuit opens (FR10) or a kill switch is used (FR8). Every `tools/call` has to pass through our guard chain with the caller's identity attached. The tools themselves are not Java methods in this application: they are downstream REST endpoints and MCP servers registered at run time.

## Options
1. **Spring AI MCP server starter.** Exposes `@Tool`-annotated beans or tool callbacks registered on a server instance. Tools can be added and removed at run time, but the tool list belongs to the server instance, not to the caller, so per-agent filtering would mean a server per agent or patching the list request. The streamable transport and security integration also change between Spring AI milestones, which is a risk for a course with a fixed deadline.
2. **Spring AI MCP client starter for downstream servers.** Fits the client side, but the gateway needs only `initialize`, `tools/list` and `tools/call`.
3. **A small JSON-RPC controller of our own** for Streamable HTTP (spec 2025-06-18) with JSON responses, plus a small client for downstream MCP servers.

## Decision
Option 3 for both sides. `McpEndpoint` implements `initialize`, `ping`, `tools/list` (filtered per agent through `ToolCallService.visibleTools`) and `tools/call` (through the pipeline). `McpClient` speaks the same protocol to downstream servers and also parses SSE-framed responses.

## Consequences
- Per-agent tool lists and the guard chain are straightforward, and the transport is about 200 lines.
- Notifications are not implemented: no server-initiated SSE stream, so no `tools/list_changed` push. Agents see changes the next time they list tools. This is acceptable because the scripted agents list tools on start.
- We own protocol conformance, so the scripted agents and the web slice test check the JSON-RPC shapes. If Spring AI later supports per-request tool filtering, the controller can be swapped: the pipeline does not depend on the transport, and ArchUnit keeps `mcp` free of persistence code.

## Evidence (fill in)
| Measure | How | Result |
|---|---|---|
| A standard MCP client (MCP Inspector) can initialize, list and call tools | Run Inspector against `http://localhost:8080/mcp` with a bearer token | _pending_ |
| Transport cost inside the measured overhead | Compare `agentgate.gateway.overhead` with a run that has every guard but the transport disabled | _pending_ |
