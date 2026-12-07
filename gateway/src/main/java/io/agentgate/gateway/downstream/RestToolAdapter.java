package io.agentgate.gateway.downstream;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.registry.ToolDefinition;
import io.agentgate.gateway.registry.ToolKind;

/**
 * Calls a plain REST endpoint. Path and query values are expanded as URI variables after the
 * template is encoded, so a value such as "C1001/../admin" is percent-encoded instead of
 * changing the path.
 */
@Component
public class RestToolAdapter implements ToolAdapter {

    private final RestClients clients;

    public RestToolAdapter(RestClients clients) {
        this.clients = clients;
    }

    @Override
    public ToolKind kind() {
        return ToolKind.REST;
    }

    @Override
    public ToolResult invoke(ToolDefinition tool, Map<String, Object> arguments) {
        URI uri = buildUri(tool, arguments);
        Map<String, Object> body = new LinkedHashMap<>();
        for (String field : tool.bodyParams()) {
            if (arguments.containsKey(field)) body.put(field, arguments.get(field));
        }
        RestClient client = clients.forTool(tool);
        try {
            RestClient.RequestBodySpec request = client.method(HttpMethod.valueOf(tool.httpMethod())).uri(uri)
                    .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_PLAIN, MediaType.ALL);
            if (!tool.bodyParams().isEmpty()) {
                request = request.contentType(MediaType.APPLICATION_JSON).body(body);
            }
            return request.exchange((req, res) -> {
                int status = res.getStatusCode().value();
                String text = new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8);
                if (status >= 500) {
                    throw new DownstreamException("Downstream returned HTTP " + status);
                }
                if (status >= 400) {
                    return ToolResult.error("Downstream rejected the call (HTTP " + status + "): " + abbreviate(text));
                }
                return ToolResult.text(text);
            });
        } catch (ResourceAccessException e) {
            throw new DownstreamException("Downstream unreachable or timed out: " + e.getMessage(), e);
        }
    }

    static URI buildUri(ToolDefinition tool, Map<String, Object> arguments) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(tool.baseUrl() + tool.pathTemplate());
        Map<String, Object> vars = new HashMap<>();
        for (Map.Entry<String, Object> e : arguments.entrySet()) {
            vars.put(e.getKey(), e.getValue() == null ? "" : String.valueOf(e.getValue()));
        }
        for (String q : tool.queryParams()) {
            if (arguments.containsKey(q)) {
                builder.queryParam(q, "{" + q + "}");
            }
        }
        return builder.encode().buildAndExpand(vars).toUri();
    }

    private static String abbreviate(String s) {
        return s.length() > 500 ? s.substring(0, 500) + "..." : s;
    }
}
