package io.agentgate.gateway.downstream;

import java.util.Map;

import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.registry.ToolDefinition;
import io.agentgate.gateway.registry.ToolKind;

/**
 * Adapter: one implementation per kind of downstream (REST, MCP), each translating a governed
 * tool call into that protocol. A new kind of downstream is a new bean.
 */
public interface ToolAdapter {

    ToolKind kind();

    /**
     * @throws DownstreamException for failures that should trip the circuit breaker
     */
    ToolResult invoke(ToolDefinition tool, Map<String, Object> arguments);
}
