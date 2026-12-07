package io.agentgate.gateway.registry;

import java.util.List;
import java.util.Map;

/**
 * Port for asking a downstream MCP server which tools it offers. Implemented in the downstream
 * package, so the registry does not depend on transport code (dependency inversion).
 */
public interface DownstreamToolDiscovery {

    record DiscoveredTool(String name, String description, Map<String, Object> inputSchema) {
    }

    List<DiscoveredTool> listTools(String mcpServerUrl);
}
