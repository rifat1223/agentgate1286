package io.agentgate.gateway.registry;

import java.time.Instant;

import io.agentgate.gateway.common.RiskLevel;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A downstream MCP server whose tools are exposed through the gateway (FR1). */
@Entity
@Table(name = "mcp_servers")
public class McpServer {

    @Id
    private String id;
    private String url;
    private String description;
    private String team;
    @Enumerated(EnumType.STRING)
    private RiskLevel defaultRisk;
    private String toolPrefix;
    private Instant createdAt;

    protected McpServer() {
    }

    public McpServer(String id, String url, String description, String team, RiskLevel defaultRisk, String toolPrefix) {
        this.id = id;
        this.url = url;
        this.description = description;
        this.team = team;
        this.defaultRisk = defaultRisk;
        this.toolPrefix = toolPrefix;
        this.createdAt = Instant.now();
    }

    public String getId() { return id; }
    public String getUrl() { return url; }
    public String getDescription() { return description; }
    public String getTeam() { return team; }
    public RiskLevel getDefaultRisk() { return defaultRisk; }
    public String getToolPrefix() { return toolPrefix; }
    public Instant getCreatedAt() { return createdAt; }
}
