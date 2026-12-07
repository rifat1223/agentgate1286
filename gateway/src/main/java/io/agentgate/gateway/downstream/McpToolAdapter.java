package io.agentgate.gateway.downstream;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.registry.DownstreamToolDiscovery;
import io.agentgate.gateway.registry.ToolDefinition;
import io.agentgate.gateway.registry.ToolKind;

/** Forwards a tool call to a downstream MCP server and also implements tool discovery for the registry. */
@Component
public class McpToolAdapter implements ToolAdapter, DownstreamToolDiscovery {

    private final McpClient client;
    private final long defaultTimeoutMs;

    public McpToolAdapter(McpClient client, AgentGateProperties props) {
        this.client = client;
        this.defaultTimeoutMs = props.downstream().defaultTimeout().toMillis();
    }

    @Override
    public ToolKind kind() {
        return ToolKind.MCP;
    }

    @Override
    @SuppressWarnings("unchecked")
    public ToolResult invoke(ToolDefinition tool, Map<String, Object> arguments) {
        if (tool.mcpServerUrl() == null) throw new DownstreamException("MCP server for " + tool.name() + " is not registered");
        long timeout = tool.timeoutMs() != null ? tool.timeoutMs() : defaultTimeoutMs;
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", tool.upstreamName());
        params.put("arguments", arguments);
        Map<String, Object> result = client.call(tool.mcpServerUrl(), "tools/call", params, timeout);
        List<Map<String, Object>> content = new ArrayList<>();
        if (result.get("content") instanceof List<?> blocks) {
            for (Object b : blocks) {
                if (b instanceof Map<?, ?> m) content.add((Map<String, Object>) m);
            }
        }
        Map<String, Object> structured = result.get("structuredContent") instanceof Map<?, ?> s
                ? (Map<String, Object>) s : null;
        return new ToolResult(content, Boolean.TRUE.equals(result.get("isError")), structured);
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<DiscoveredTool> listTools(String mcpServerUrl) {
        List<DiscoveredTool> out = new ArrayList<>();
        String cursor = null;
        do {
            Map<String, Object> params = cursor == null ? Map.<String, Object>of() : Map.<String, Object>of("cursor", cursor);
            Map<String, Object> result = client.call(mcpServerUrl, "tools/list", params, defaultTimeoutMs);
            if (result.get("tools") instanceof List<?> tools) {
                for (Object t : tools) {
                    if (t instanceof Map<?, ?> m) {
                        Map<String, Object> tool = (Map<String, Object>) m;
                        Map<String, Object> schema = tool.get("inputSchema") instanceof Map<?, ?> s
                                ? (Map<String, Object>) s : Map.of("type", "object");
                        out.add(new DiscoveredTool(String.valueOf(tool.get("name")),
                                String.valueOf(tool.getOrDefault("description", "")), schema));
                    }
                }
            }
            cursor = result.get("nextCursor") instanceof String c ? c : null;
        } while (cursor != null && out.size() < 1000);
        return out;
    }
}
