package io.agentgate.gateway.downstream;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;

import io.agentgate.gateway.common.Json;

/**
 * Small MCP client for the Streamable HTTP transport (spec 2025-06-18): initialises a session
 * per server, then sends JSON-RPC requests. Handles both JSON and SSE-framed responses.
 */
@Component
public class McpClient {

    public static final String PROTOCOL_VERSION = "2025-06-18";

    private final RestClients clients;
    private final Json json;
    private final Map<String, String> sessions = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();

    public McpClient(RestClients clients, Json json) {
        this.clients = clients;
        this.json = json;
    }

    /** Sends a request and returns its "result" object; JSON-RPC errors become DownstreamException. */
    public Map<String, Object> call(String url, String method, Map<String, Object> params, long timeoutMs) {
        if (!sessions.containsKey(url)) initialise(url, timeoutMs);
        Response response = post(url, method, params, timeoutMs, sessions.get(url));
        if (response.status() == 404) { // session expired on the server: start a new one once
            sessions.remove(url);
            initialise(url, timeoutMs);
            response = post(url, method, params, timeoutMs, sessions.get(url));
        }
        return resultOf(response);
    }

    private void initialise(String url, long timeoutMs) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("protocolVersion", PROTOCOL_VERSION);
        params.put("capabilities", Map.of());
        params.put("clientInfo", Map.of("name", "agentgate", "version", "1.0.0"));
        Response response = post(url, "initialize", params, timeoutMs, null);
        resultOf(response);
        String sessionId = response.sessionId() == null ? "" : response.sessionId();
        sessions.put(url, sessionId);
        notifyInitialised(url, timeoutMs, sessionId);
    }

    private void notifyInitialised(String url, long timeoutMs, String sessionId) {
        Map<String, Object> message = Map.of("jsonrpc", "2.0", "method", "notifications/initialized");
        try {
            var spec = clients.forTimeout(timeoutMs).post().uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                    .header("MCP-Protocol-Version", PROTOCOL_VERSION);
            if (!sessionId.isEmpty()) spec = spec.header("Mcp-Session-Id", sessionId);
            spec.body(json.write(message)).retrieve().toBodilessEntity();
        } catch (RuntimeException e) {
            throw new DownstreamException("MCP server did not accept notifications/initialized: " + e.getMessage(), e);
        }
    }

    private record Response(int status, String body, String sessionId, boolean sse) {
    }

    private Response post(String url, String method, Map<String, Object> params, long timeoutMs, String sessionId) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("jsonrpc", "2.0");
        message.put("id", ids.incrementAndGet());
        message.put("method", method);
        if (params != null) message.put("params", params);
        try {
            var spec = clients.forTimeout(timeoutMs).post().uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                    .header("MCP-Protocol-Version", PROTOCOL_VERSION);
            if (sessionId != null && !sessionId.isEmpty()) spec = spec.header("Mcp-Session-Id", sessionId);
            return spec.body(json.write(message)).exchange((req, res) -> {
                MediaType type = res.getHeaders().getContentType();
                boolean sse = type != null && type.isCompatibleWith(MediaType.TEXT_EVENT_STREAM);
                return new Response(res.getStatusCode().value(),
                        new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8),
                        res.getHeaders().getFirst("Mcp-Session-Id"), sse);
            });
        } catch (ResourceAccessException e) {
            throw new DownstreamException("MCP server unreachable or timed out: " + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> resultOf(Response response) {
        if (response.status() >= 500) throw new DownstreamException("MCP server returned HTTP " + response.status());
        if (response.status() >= 400) throw new DownstreamException("MCP server rejected the request: HTTP " + response.status());
        String payload = response.sse() ? lastSseData(response.body()) : response.body();
        Map<String, Object> message = json.readMap(payload);
        if (message.get("error") instanceof Map<?, ?> error) {
            throw new DownstreamException("MCP error " + error.get("code") + ": " + error.get("message"));
        }
        return message.get("result") instanceof Map<?, ?> r ? (Map<String, Object>) r : Map.of();
    }

    /** For an SSE response, the JSON-RPC response is the data of the last event. */
    static String lastSseData(String body) {
        String last = null;
        StringBuilder current = new StringBuilder();
        for (String line : body.split("\r?\n")) {
            if (line.startsWith("data:")) {
                if (!current.isEmpty()) current.append('\n');
                current.append(line.substring(5).trim());
            } else if (line.isBlank() && !current.isEmpty()) {
                last = current.toString();
                current.setLength(0);
            }
        }
        if (!current.isEmpty()) last = current.toString();
        if (last == null) throw new DownstreamException("Empty SSE response from MCP server");
        return last;
    }
}
