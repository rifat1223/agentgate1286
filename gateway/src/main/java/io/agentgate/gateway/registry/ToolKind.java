package io.agentgate.gateway.registry;

/** How the gateway reaches a tool: a plain REST endpoint or a tool on a downstream MCP server. */
public enum ToolKind {
    REST, MCP
}
