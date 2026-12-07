package io.agentgate.gateway.admin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import io.agentgate.gateway.common.PageResponse;
import io.agentgate.gateway.common.RiskLevel;
import io.agentgate.gateway.health.ToolHealth;
import io.agentgate.gateway.registry.McpServer;
import io.agentgate.gateway.registry.Tool;
import io.agentgate.gateway.registry.ToolService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Tool registry administration (FR1) and downstream health (FR10). Admin role. */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Tools", description = "Register, import and tune tools")
public class ToolAdminController {

    public record ToolView(String name, String description, String kind, String riskLevel, String team,
                           boolean writeTool, boolean enabled, String httpMethod, String endpoint, String mcpServerId,
                           Integer timeoutMs, Integer ratePerSecond, Long dailyQuota, Integer maxResultChars,
                           Object inputSchema) {
    }

    public record RegisterRestTool(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9_-]{1,64}$") String name,
            String description,
            RiskLevel riskLevel,
            String team,
            Boolean writeTool,
            @Pattern(regexp = "^(GET|POST|PUT|PATCH|DELETE)$") String httpMethod,
            @NotBlank @Pattern(regexp = "^https?://.+") String baseUrl,
            @NotBlank @Pattern(regexp = "^/.*") String pathTemplate,
            List<String> queryParams,
            List<String> bodyParams,
            @NotNull Map<String, Object> inputSchema,
            @Min(100) @Max(120000) Integer timeoutMs,
            @Min(1) Integer ratePerSecond,
            @Min(1) Long dailyQuota,
            @Min(256) Integer maxResultChars) {
    }

    public record UpdateTool(String description, RiskLevel riskLevel, String team, Boolean writeTool, Boolean enabled,
                             @Min(100) @Max(120000) Integer timeoutMs, @Min(1) Integer ratePerSecond,
                             @Min(1) Long dailyQuota, @Min(256) Integer maxResultChars) {
    }

    public record ImportOpenApi(@NotBlank String spec, String baseUrl, String team, RiskLevel defaultRisk) {
    }

    public record RegisterMcpServer(@NotBlank @Pattern(regexp = "^[A-Za-z0-9_-]{1,40}$") String id,
                                    @NotBlank @Pattern(regexp = "^https?://.+") String url, String description,
                                    String team, RiskLevel defaultRisk,
                                    @Pattern(regexp = "^[A-Za-z0-9_-]{0,20}$") String toolPrefix) {
    }

    private final ToolService tools;
    private final ToolHealth health;
    private final io.agentgate.gateway.common.Json json;

    public ToolAdminController(ToolService tools, ToolHealth health, io.agentgate.gateway.common.Json json) {
        this.tools = tools;
        this.health = health;
        this.json = json;
    }

    @Operation(summary = "List tools")
    @GetMapping("/tools")
    public PageResponse<ToolView> list(@ParameterObject @PageableDefault(size = 50, sort = "name") Pageable pageable) {
        return PageResponse.of(tools.list(pageable), this::view);
    }

    @Operation(summary = "Get one tool")
    @GetMapping("/tools/{name}")
    public ToolView get(@PathVariable String name) {
        return view(tools.get(name));
    }

    @Operation(summary = "Register a REST endpoint as a tool")
    @PostMapping("/tools")
    @ResponseStatus(HttpStatus.CREATED)
    public ToolView register(@Valid @RequestBody RegisterRestTool r) {
        return view(tools.registerRest(new ToolService.RestToolSpec(r.name(), r.description(), r.riskLevel(), r.team(),
                r.writeTool(), r.httpMethod(), r.baseUrl(), r.pathTemplate(), r.queryParams(), r.bodyParams(),
                r.inputSchema(), r.timeoutMs(), r.ratePerSecond(), r.dailyQuota(), r.maxResultChars())));
    }

    @Operation(summary = "Change a tool's risk level, limits or status")
    @PatchMapping("/tools/{name}")
    public ToolView update(@PathVariable String name, @Valid @RequestBody UpdateTool u) {
        return view(tools.update(name, new ToolService.ToolSettings(u.description(), u.riskLevel(), u.team(),
                u.writeTool(), u.enabled(), u.timeoutMs(), u.ratePerSecond(), u.dailyQuota(), u.maxResultChars())));
    }

    @Operation(summary = "Remove a tool")
    @DeleteMapping("/tools/{name}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String name) {
        tools.delete(name);
    }

    @Operation(summary = "Import tools from an OpenAPI document given as text (YAML or JSON)")
    @PostMapping(path = "/tools/import/openapi", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ToolService.ImportResult importOpenApi(@Valid @RequestBody ImportOpenApi r) {
        return tools.importOpenApi(r.spec(), r.baseUrl(), r.team(), r.defaultRisk());
    }

    @Operation(summary = "Import tools from an uploaded OpenAPI file")
    @PostMapping(path = "/tools/import/openapi", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ToolService.ImportResult importOpenApiFile(@RequestPart("file") MultipartFile file,
                                                      @RequestParam(required = false) String baseUrl,
                                                      @RequestParam(required = false) String team,
                                                      @RequestParam(required = false) String defaultRisk) throws IOException {
        return tools.importOpenApi(new String(file.getBytes(), StandardCharsets.UTF_8), baseUrl, team,
                defaultRisk == null ? null : RiskLevel.parse(defaultRisk, null));
    }

    @Operation(summary = "Register a downstream MCP server and import its tools")
    @PostMapping("/mcp-servers")
    @ResponseStatus(HttpStatus.CREATED)
    public ToolService.ImportResult registerMcpServer(@Valid @RequestBody RegisterMcpServer r) {
        return tools.registerMcpServer(r.id(), r.url(), r.description(), r.team(), r.defaultRisk(), r.toolPrefix());
    }

    @Operation(summary = "List downstream MCP servers")
    @GetMapping("/mcp-servers")
    public PageResponse<McpServer> servers(@ParameterObject @PageableDefault(size = 50, sort = "id") Pageable pageable) {
        return PageResponse.of(tools.listServers(pageable));
    }

    @Operation(summary = "Circuit breaker state per tool")
    @GetMapping("/tools-health")
    public List<ToolHealth.ToolHealthStatus> health() {
        return health.snapshot();
    }

    @Operation(summary = "Close a tool's circuit breaker by hand")
    @PostMapping("/tools-health/{name}/reset")
    public Map<String, Object> resetHealth(@PathVariable String name) {
        health.reset(name);
        return Map.of("tool", name, "reset", true);
    }

    private ToolView view(Tool t) {
        String endpoint = t.getBaseUrl() == null ? null : t.getBaseUrl() + t.getPathTemplate();
        return new ToolView(t.getName(), t.getDescription(), t.getKind().name(),
                t.getRiskLevel() == null ? null : t.getRiskLevel().name(), t.getTeam(), t.isWriteTool(), t.isEnabled(),
                t.getHttpMethod(), endpoint, t.getMcpServerId(), t.getTimeoutMs(), t.getRatePerSecond(),
                t.getDailyQuota(), t.getMaxResultChars(), json.readMap(t.getInputSchema()));
    }
}
