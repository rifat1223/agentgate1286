package io.agentgate.gateway.registry;

import java.time.Instant;

import io.agentgate.gateway.common.RiskLevel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** A tool behind the gateway (FR1). The input schema is stored as JSON text. */
@Entity
@Table(name = "tools")
public class Tool {

    @Id
    private String name;

    @Column(length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    private ToolKind kind;

    @Enumerated(EnumType.STRING)
    private RiskLevel riskLevel;

    private String team;

    @Column(columnDefinition = "text")
    private String inputSchema;

    /** True when the call changes something downstream; counts toward the blast-radius cap (FR6). */
    private boolean writeTool;

    private boolean enabled = true;

    // REST binding
    private String httpMethod;
    private String baseUrl;
    private String pathTemplate;
    private String queryParams;
    private String bodyParams;

    // MCP binding
    private String mcpServerId;
    private String upstreamName;

    // Per-tool overrides (null = gateway default)
    private Integer timeoutMs;
    private Integer ratePerSecond;
    private Long dailyQuota;
    private Integer maxResultChars;

    private Instant createdAt;
    private Instant updatedAt;

    @Version
    private long version;

    protected Tool() {
    }

    public Tool(String name, ToolKind kind) {
        this.name = name;
        this.kind = kind;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void touch() { this.updatedAt = Instant.now(); }

    public String getName() { return name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public ToolKind getKind() { return kind; }
    public RiskLevel getRiskLevel() { return riskLevel; }
    public void setRiskLevel(RiskLevel riskLevel) { this.riskLevel = riskLevel; }
    public String getTeam() { return team; }
    public void setTeam(String team) { this.team = team; }
    public String getInputSchema() { return inputSchema; }
    public void setInputSchema(String inputSchema) { this.inputSchema = inputSchema; }
    public boolean isWriteTool() { return writeTool; }
    public void setWriteTool(boolean writeTool) { this.writeTool = writeTool; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getHttpMethod() { return httpMethod; }
    public void setHttpMethod(String httpMethod) { this.httpMethod = httpMethod; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public String getPathTemplate() { return pathTemplate; }
    public void setPathTemplate(String pathTemplate) { this.pathTemplate = pathTemplate; }
    public String getQueryParams() { return queryParams; }
    public void setQueryParams(String queryParams) { this.queryParams = queryParams; }
    public String getBodyParams() { return bodyParams; }
    public void setBodyParams(String bodyParams) { this.bodyParams = bodyParams; }
    public String getMcpServerId() { return mcpServerId; }
    public void setMcpServerId(String mcpServerId) { this.mcpServerId = mcpServerId; }
    public String getUpstreamName() { return upstreamName; }
    public void setUpstreamName(String upstreamName) { this.upstreamName = upstreamName; }
    public Integer getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(Integer timeoutMs) { this.timeoutMs = timeoutMs; }
    public Integer getRatePerSecond() { return ratePerSecond; }
    public void setRatePerSecond(Integer ratePerSecond) { this.ratePerSecond = ratePerSecond; }
    public Long getDailyQuota() { return dailyQuota; }
    public void setDailyQuota(Long dailyQuota) { this.dailyQuota = dailyQuota; }
    public Integer getMaxResultChars() { return maxResultChars; }
    public void setMaxResultChars(Integer maxResultChars) { this.maxResultChars = maxResultChars; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
