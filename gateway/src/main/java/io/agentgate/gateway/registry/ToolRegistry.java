package io.agentgate.gateway.registry;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import io.agentgate.gateway.common.Json;

/**
 * In-memory catalogue of tools used on every call. Reloaded after each committed change and
 * every few seconds; if the database is down the last good copy stays in use (QA4).
 */
@Component
public class ToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistry.class);

    /** Published after tools are added, changed or removed. */
    public record ToolsChangedEvent(String reason) {
    }

    private final ToolRepository tools;
    private final McpServerRepository servers;
    private final Json json;
    private volatile Map<String, ToolDefinition> byName = Map.of();

    public ToolRegistry(ToolRepository tools, McpServerRepository servers, Json json) {
        this.tools = tools;
        this.servers = servers;
        this.json = json;
    }

    public Optional<ToolDefinition> find(String name) {
        return Optional.ofNullable(byName.get(name));
    }

    public Collection<ToolDefinition> all() {
        return byName.values();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        refresh();
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onChange(ToolsChangedEvent event) {
        refresh();
    }

    @Scheduled(fixedDelayString = "${agentgate.policy.refresh-interval-ms:5000}")
    public void refresh() {
        try {
            Map<String, String> serverUrls = new HashMap<>();
            servers.findAll().forEach(s -> serverUrls.put(s.getId(), s.getUrl()));
            Map<String, ToolDefinition> next = new HashMap<>();
            for (Tool t : tools.findAll()) {
                next.put(t.getName(), toDefinition(t, serverUrls.get(t.getMcpServerId())));
            }
            byName = Map.copyOf(next);
        } catch (RuntimeException e) {
            log.warn("Tool registry refresh failed, keeping {} cached tools: {}", byName.size(), e.getMessage());
        }
    }

    ToolDefinition toDefinition(Tool t, String mcpServerUrl) {
        return new ToolDefinition(t.getName(), t.getDescription(), t.getKind(), t.getRiskLevel(), t.getTeam(),
                json.readMap(t.getInputSchema()), t.isWriteTool(), t.isEnabled(), t.getHttpMethod(), t.getBaseUrl(),
                t.getPathTemplate(), split(t.getQueryParams()), split(t.getBodyParams()), mcpServerUrl,
                t.getUpstreamName(), t.getTimeoutMs(), t.getRatePerSecond(), t.getDailyQuota(), t.getMaxResultChars());
    }

    private static List<String> split(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        return Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
