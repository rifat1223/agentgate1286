package io.agentgate.gateway.registry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.agentgate.gateway.common.BadRequestException;
import io.agentgate.gateway.common.ConflictException;
import io.agentgate.gateway.common.Json;
import io.agentgate.gateway.common.NotFoundException;
import io.agentgate.gateway.common.RiskLevel;

/** Registering, importing and changing tools (FR1). Every change refreshes the in-memory registry. */
@Service
public class ToolService {

    /** Fields an admin may set on a REST tool. Null means "leave as is" on update. */
    public record RestToolSpec(String name, String description, RiskLevel riskLevel, String team, Boolean writeTool,
                               String httpMethod, String baseUrl, String pathTemplate, List<String> queryParams,
                               List<String> bodyParams, Map<String, Object> inputSchema, Integer timeoutMs,
                               Integer ratePerSecond, Long dailyQuota, Integer maxResultChars) {
    }

    public record ToolSettings(String description, RiskLevel riskLevel, String team, Boolean writeTool, Boolean enabled,
                               Integer timeoutMs, Integer ratePerSecond, Long dailyQuota, Integer maxResultChars) {
    }

    public record ImportResult(List<String> created, List<String> updated) {
    }

    private final ToolRepository tools;
    private final McpServerRepository servers;
    private final OpenApiImporter importer;
    private final DownstreamToolDiscovery discovery;
    private final Json json;
    private final ApplicationEventPublisher events;

    public ToolService(ToolRepository tools, McpServerRepository servers, OpenApiImporter importer,
                       DownstreamToolDiscovery discovery, Json json, ApplicationEventPublisher events) {
        this.tools = tools;
        this.servers = servers;
        this.importer = importer;
        this.discovery = discovery;
        this.json = json;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Page<Tool> list(Pageable pageable) {
        return tools.findAll(pageable);
    }

    @Transactional(readOnly = true)
    public Tool get(String name) {
        return tools.findById(name).orElseThrow(() -> new NotFoundException("No tool '" + name + "'"));
    }

    @Transactional
    public Tool registerRest(RestToolSpec spec) {
        if (tools.existsById(spec.name())) throw new ConflictException("Tool '" + spec.name() + "' already exists");
        if (spec.inputSchema() == null || !"object".equals(spec.inputSchema().get("type"))) {
            throw new BadRequestException("inputSchema must be a JSON Schema with type 'object'");
        }
        Tool t = new Tool(spec.name(), ToolKind.REST);
        t.setDescription(spec.description());
        t.setRiskLevel(spec.riskLevel() == null ? RiskLevel.MEDIUM : spec.riskLevel());
        t.setTeam(spec.team());
        String method = spec.httpMethod() == null ? "GET" : spec.httpMethod().toUpperCase(java.util.Locale.ROOT);
        t.setHttpMethod(method);
        t.setWriteTool(spec.writeTool() != null ? spec.writeTool() : !"GET".equals(method));
        t.setBaseUrl(spec.baseUrl());
        t.setPathTemplate(spec.pathTemplate());
        t.setQueryParams(spec.queryParams() == null ? "" : String.join(",", spec.queryParams()));
        t.setBodyParams(spec.bodyParams() == null ? "" : String.join(",", spec.bodyParams()));
        t.setInputSchema(json.write(spec.inputSchema()));
        t.setTimeoutMs(spec.timeoutMs());
        t.setRatePerSecond(spec.ratePerSecond());
        t.setDailyQuota(spec.dailyQuota());
        t.setMaxResultChars(spec.maxResultChars());
        tools.save(t);
        events.publishEvent(new ToolRegistry.ToolsChangedEvent("registered " + t.getName()));
        return t;
    }

    /**
     * Imports every operation in an OpenAPI document. Existing tools with the same name keep their
     * risk level and limits (an admin may have tuned them) but get the new schema and binding.
     */
    @Transactional
    public ImportResult importOpenApi(String specText, String baseUrl, String team, RiskLevel defaultRisk) {
        List<String> created = new ArrayList<>();
        List<String> updated = new ArrayList<>();
        for (OpenApiImporter.ToolDraft d : importer.parse(specText, baseUrl, defaultRisk)) {
            Tool t = tools.findById(d.name()).orElse(null);
            if (t == null) {
                t = new Tool(d.name(), ToolKind.REST);
                t.setRiskLevel(d.risk());
                t.setWriteTool(d.writeTool());
                created.add(d.name());
            } else {
                if (t.getKind() != ToolKind.REST) throw new ConflictException("'" + d.name() + "' is an MCP tool");
                updated.add(d.name());
            }
            t.setDescription(d.description());
            t.setTeam(team);
            t.setHttpMethod(d.httpMethod());
            t.setBaseUrl(d.baseUrl());
            t.setPathTemplate(d.pathTemplate());
            t.setQueryParams(String.join(",", d.queryParams()));
            t.setBodyParams(String.join(",", d.bodyParams()));
            t.setInputSchema(json.write(d.inputSchema()));
            t.touch();
            tools.save(t);
        }
        events.publishEvent(new ToolRegistry.ToolsChangedEvent("openapi import"));
        return new ImportResult(created, updated);
    }

    /** Registers a downstream MCP server and imports the tools it lists. */
    @Transactional
    public ImportResult registerMcpServer(String id, String url, String description, String team,
                                          RiskLevel defaultRisk, String toolPrefix) {
        if (servers.existsById(id)) throw new ConflictException("MCP server '" + id + "' already exists");
        RiskLevel risk = defaultRisk == null ? RiskLevel.MEDIUM : defaultRisk;
        String prefix = toolPrefix == null ? "" : toolPrefix;
        servers.save(new McpServer(id, url, description, team, risk, prefix));
        List<String> created = new ArrayList<>();
        for (DownstreamToolDiscovery.DiscoveredTool d : discovery.listTools(url)) {
            String name = OpenApiImporter.toolName(prefix + d.name(), "", "");
            if (tools.existsById(name)) throw new ConflictException("Tool '" + name + "' already exists; use a prefix");
            Tool t = new Tool(name, ToolKind.MCP);
            t.setDescription(d.description());
            t.setRiskLevel(risk);
            t.setTeam(team);
            t.setWriteTool(risk != RiskLevel.LOW);
            t.setMcpServerId(id);
            t.setUpstreamName(d.name());
            t.setInputSchema(json.write(d.inputSchema() == null ? Map.of("type", "object") : d.inputSchema()));
            tools.save(t);
            created.add(name);
        }
        events.publishEvent(new ToolRegistry.ToolsChangedEvent("mcp server " + id));
        return new ImportResult(created, List.of());
    }

    @Transactional
    public Tool update(String name, ToolSettings s) {
        Tool t = get(name);
        if (s.description() != null) t.setDescription(s.description());
        if (s.riskLevel() != null) t.setRiskLevel(s.riskLevel());
        if (s.team() != null) t.setTeam(s.team());
        if (s.writeTool() != null) t.setWriteTool(s.writeTool());
        if (s.enabled() != null) t.setEnabled(s.enabled());
        if (s.timeoutMs() != null) t.setTimeoutMs(s.timeoutMs());
        if (s.ratePerSecond() != null) t.setRatePerSecond(s.ratePerSecond());
        if (s.dailyQuota() != null) t.setDailyQuota(s.dailyQuota());
        if (s.maxResultChars() != null) t.setMaxResultChars(s.maxResultChars());
        t.touch();
        events.publishEvent(new ToolRegistry.ToolsChangedEvent("updated " + name));
        return t;
    }

    @Transactional
    public void delete(String name) {
        tools.delete(get(name));
        events.publishEvent(new ToolRegistry.ToolsChangedEvent("deleted " + name));
    }

    @Transactional(readOnly = true)
    public Page<McpServer> listServers(Pageable pageable) {
        return servers.findAll(pageable);
    }

    @Transactional(readOnly = true)
    public long count() {
        return tools.count();
    }
}
