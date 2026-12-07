package io.agentgate.gateway.mcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import io.agentgate.gateway.common.Json;
import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.pipeline.ApprovalMode;
import io.agentgate.gateway.pipeline.ToolCallPipeline;
import io.agentgate.gateway.pipeline.ToolCallService;
import io.agentgate.gateway.registry.ToolDefinition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * The single MCP endpoint agents talk to (Streamable HTTP transport, spec 2025-06-18, JSON
 * responses). Supports initialize, ping, tools/list and tools/call. Each agent sees only the
 * tools its policies could allow. Why this is hand-written rather than the Spring AI MCP server
 * starter: see ADR-0002.
 *
 * Request headers:
 *   Authorization: Bearer (agent token)        required
 *   X-AgentGate-User: end user the agent acts for   optional
 *   X-AgentGate-Approval-Mode: wait | async   optional, default wait
 */
@RestController
@Tag(name = "MCP", description = "Model Context Protocol endpoint for agents")
public class McpEndpoint {

    static final Set<String> SUPPORTED_VERSIONS = Set.of("2025-06-18", "2025-03-26");
    static final String LATEST_VERSION = "2025-06-18";
    private static final Pattern USER_ID = Pattern.compile("^[A-Za-z0-9._@:-]{1,128}$");
    private static final int MAX_BODY_CHARS = 512 * 1024;

    private final ToolCallService calls;
    private final Json json;

    public McpEndpoint(ToolCallService calls, Json json) {
        this.calls = calls;
        this.json = json;
    }

    @Operation(summary = "MCP JSON-RPC request (initialize, ping, tools/list, tools/call)")
    @PostMapping(path = "/mcp", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @SuppressWarnings("unchecked")
    public ResponseEntity<Object> handle(@RequestBody String body, Authentication authentication,
                                         @RequestHeader(name = "X-AgentGate-User", required = false) String userId,
                                         @RequestHeader(name = "X-AgentGate-Approval-Mode", required = false) String mode) {
        if (body.length() > MAX_BODY_CHARS) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(JsonRpc.error(null, -32600, "Request too large"));
        }
        Object parsed;
        try {
            parsed = json.readAny(body);
        } catch (RuntimeException e) {
            return ResponseEntity.ok(JsonRpc.error(null, JsonRpc.PARSE_ERROR, "Parse error"));
        }
        if (parsed instanceof List<?>) {
            return ResponseEntity.ok(JsonRpc.error(null, JsonRpc.INVALID_REQUEST, "Batch requests are not supported"));
        }
        if (!(parsed instanceof Map<?, ?> raw)) {
            return ResponseEntity.ok(JsonRpc.error(null, JsonRpc.INVALID_REQUEST, "Request must be a JSON object"));
        }
        Map<String, Object> request = (Map<String, Object>) raw;
        Object id = request.get("id");
        if (!(request.get("method") instanceof String method) || !"2.0".equals(request.get("jsonrpc"))) {
            return ResponseEntity.ok(JsonRpc.error(id, JsonRpc.INVALID_REQUEST, "Not a JSON-RPC 2.0 request"));
        }
        if (id == null) {
            return ResponseEntity.accepted().build(); // notification (e.g. notifications/initialized)
        }
        if (userId != null && !USER_ID.matcher(userId).matches()) {
            return ResponseEntity.ok(JsonRpc.error(id, JsonRpc.INVALID_PARAMS, "Invalid X-AgentGate-User header"));
        }
        Map<String, Object> params = request.get("params") instanceof Map<?, ?> p ? (Map<String, Object>) p : Map.of();
        String agentId = agentId(authentication);

        return switch (method) {
            case "initialize" -> initialize(id, params);
            case "ping" -> ResponseEntity.ok(JsonRpc.result(id, Map.of()));
            case "tools/list" -> ResponseEntity.ok(JsonRpc.result(id, Map.of("tools", listTools(agentId))));
            case "tools/call" -> callTool(id, params, authentication, agentId, userId, mode);
            default -> ResponseEntity.ok(JsonRpc.error(id, JsonRpc.METHOD_NOT_FOUND, "Method not found: " + method));
        };
    }

    @GetMapping("/mcp")
    public ResponseEntity<Void> noServerStream() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).build(); // no server-initiated SSE stream
    }

    @DeleteMapping("/mcp")
    public ResponseEntity<Void> endSession() {
        return ResponseEntity.ok().build();
    }

    private ResponseEntity<Object> initialize(Object id, Map<String, Object> params) {
        Object requested = params.get("protocolVersion");
        String version = requested instanceof String v && SUPPORTED_VERSIONS.contains(v) ? v : LATEST_VERSION;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("protocolVersion", version);
        result.put("capabilities", Map.of("tools", Map.of("listChanged", false)));
        result.put("serverInfo", Map.of("name", "agentgate", "title", "AgentGate", "version", "1.0.0"));
        result.put("instructions", "All tool calls are governed by policy, may need human approval, and are audited.");
        return ResponseEntity.ok().header("Mcp-Session-Id", UUID.randomUUID().toString())
                .body(JsonRpc.result(id, result));
    }

    private List<Map<String, Object>> listTools(String agentId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ToolDefinition t : calls.visibleTools(agentId)) {
            Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("name", t.name());
            tool.put("description", t.description() == null ? "" : t.description());
            tool.put("inputSchema", t.inputSchema());
            tool.put("annotations", Map.of("readOnlyHint", !t.writeTool(), "destructiveHint", t.writeTool()));
            tool.put("_meta", Map.of("agentgate/risk", t.riskLevel().name().toLowerCase(java.util.Locale.ROOT),
                    "agentgate/team", t.team() == null ? "" : t.team()));
            out.add(tool);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private ResponseEntity<Object> callTool(Object id, Map<String, Object> params, Authentication authentication,
                                            String agentId, String userId, String mode) {
        if (!(params.get("name") instanceof String name) || name.isBlank()) {
            return ResponseEntity.ok(JsonRpc.error(id, JsonRpc.INVALID_PARAMS, "params.name is required"));
        }
        Object args = params.get("arguments");
        if (args != null && !(args instanceof Map<?, ?>)) {
            return ResponseEntity.ok(JsonRpc.error(id, JsonRpc.INVALID_PARAMS, "params.arguments must be an object"));
        }
        Map<String, Object> arguments = args == null ? new LinkedHashMap<>() : (Map<String, Object>) args;
        ToolCallPipeline.PipelineResult r = calls.call(authentication, agentId, userId, name, arguments,
                ApprovalMode.parse(mode));
        return ResponseEntity.ok()
                .header("X-AgentGate-Call-Id", r.callId())
                .header("X-AgentGate-Overhead-Ms", String.valueOf(r.recorded().overheadMs()))
                .header("X-AgentGate-Outcome", r.recorded().outcome())
                .body(JsonRpc.result(id, toMcp(r.result(), r)));
    }

    private static Map<String, Object> toMcp(ToolResult result, ToolCallPipeline.PipelineResult r) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("content", result.content());
        if (result.structuredContent() != null) out.put("structuredContent", result.structuredContent());
        out.put("isError", result.isError());
        out.put("_meta", Map.of("agentgate/callId", r.callId(), "agentgate/outcome", r.recorded().outcome(),
                "agentgate/overheadMs", r.recorded().overheadMs()));
        return out;
    }

    static String agentId(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwt) return jwt.getToken().getSubject();
        return authentication == null ? "anonymous" : authentication.getName();
    }
}
