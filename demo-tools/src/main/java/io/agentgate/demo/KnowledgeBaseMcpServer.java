package io.agentgate.demo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * A minimal MCP server (Streamable HTTP transport, JSON responses) with two read-only tools:
 * kb_search and kb_get_article. AgentGate registers it as a downstream MCP server (FR1).
 */
@RestController
public class KnowledgeBaseMcpServer {

    private final SupportData data;

    public KnowledgeBaseMcpServer(SupportData data) {
        this.data = data;
    }

    @PostMapping(path = "/mcp", consumes = "application/json", produces = "application/json")
    public ResponseEntity<Map<String, Object>> handle(@RequestBody Map<String, Object> request) {
        Object id = request.get("id");
        String method = String.valueOf(request.get("method"));
        if (id == null) {
            return ResponseEntity.accepted().build(); // notification, e.g. notifications/initialized
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> params = request.get("params") instanceof Map<?, ?> p ? (Map<String, Object>) p : Map.of();
        return switch (method) {
            case "initialize" -> ResponseEntity.ok()
                    .header("Mcp-Session-Id", UUID.randomUUID().toString())
                    .body(result(id, Map.of(
                            "protocolVersion", "2025-06-18",
                            "capabilities", Map.of("tools", Map.of()),
                            "serverInfo", Map.of("name", "demo-kb", "version", "1.0.0"))));
            case "ping" -> ResponseEntity.ok(result(id, Map.of()));
            case "tools/list" -> ResponseEntity.ok(result(id, Map.of("tools", tools())));
            case "tools/call" -> ResponseEntity.ok(result(id, call(params)));
            default -> ResponseEntity.ok(error(id, -32601, "Method not found: " + method));
        };
    }

    private List<Map<String, Object>> tools() {
        return List.of(
                Map.of("name", "kb_search",
                        "description", "Search the help-centre knowledge base",
                        "inputSchema", Map.of("type", "object",
                                "properties", Map.of("query", Map.of("type", "string", "maxLength", 200)),
                                "required", List.of("query"),
                                "additionalProperties", false)),
                Map.of("name", "kb_get_article",
                        "description", "Fetch one knowledge-base article by id",
                        "inputSchema", Map.of("type", "object",
                                "properties", Map.of("articleId", Map.of("type", "string", "pattern", "^KB-[0-9]{1,4}$")),
                                "required", List.of("articleId"),
                                "additionalProperties", false)));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> call(Map<String, Object> params) {
        String name = String.valueOf(params.get("name"));
        Map<String, Object> args = params.get("arguments") instanceof Map<?, ?> a ? (Map<String, Object>) a : Map.of();
        String text;
        boolean isError = false;
        switch (name) {
            case "kb_search" -> {
                String q = String.valueOf(args.getOrDefault("query", "")).toLowerCase(Locale.ROOT);
                List<String> hits = new ArrayList<>();
                data.articles().forEach((k, v) -> {
                    if (v.toLowerCase(Locale.ROOT).contains(q) || q.isBlank()) hits.add(k + ": " + v);
                });
                text = hits.isEmpty() ? "No articles found." : String.join("\n", hits);
            }
            case "kb_get_article" -> {
                String article = data.articles().get(String.valueOf(args.get("articleId")));
                isError = article == null;
                text = article == null ? "Article not found" : article;
            }
            default -> {
                isError = true;
                text = "Unknown tool " + name;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("content", List.of(Map.of("type", "text", "text", text)));
        out.put("isError", isError);
        return out;
    }

    private static Map<String, Object> result(Object id, Object result) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        m.put("result", result);
        return m;
    }

    private static Map<String, Object> error(Object id, int code, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        m.put("error", Map.of("code", code, "message", message));
        return m;
    }
}
