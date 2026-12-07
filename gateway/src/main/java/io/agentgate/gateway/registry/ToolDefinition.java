package io.agentgate.gateway.registry;

import java.util.List;
import java.util.Map;

import io.agentgate.gateway.common.RiskLevel;

/**
 * Immutable runtime view of a tool, with the schema already parsed. This is what the call
 * pipeline and the MCP endpoint work with; the JPA entity never leaves the registry.
 */
public record ToolDefinition(
        String name,
        String description,
        ToolKind kind,
        RiskLevel riskLevel,
        String team,
        Map<String, Object> inputSchema,
        boolean writeTool,
        boolean enabled,
        String httpMethod,
        String baseUrl,
        String pathTemplate,
        List<String> queryParams,
        List<String> bodyParams,
        String mcpServerUrl,
        String upstreamName,
        Integer timeoutMs,
        Integer ratePerSecond,
        Long dailyQuota,
        Integer maxResultChars) {
}
