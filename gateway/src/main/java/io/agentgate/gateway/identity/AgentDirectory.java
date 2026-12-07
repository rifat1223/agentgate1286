package io.agentgate.gateway.identity;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * In-memory copy of all agents so a tool call never waits on the database (QA2) and keeps
 * working while the database is down (QA4). Reloaded every 5 seconds and after every change.
 */
@Component
public class AgentDirectory {

    private static final Logger log = LoggerFactory.getLogger(AgentDirectory.class);

    private final AgentRepository repository;
    private volatile Map<String, AgentProfile> agents = Map.of();

    public AgentDirectory(AgentRepository repository) {
        this.repository = repository;
    }

    public Optional<AgentProfile> find(String clientId) {
        return Optional.ofNullable(agents.get(clientId));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        refresh();
    }

    /** Runs after the change is committed, so the reload sees it. */
    @TransactionalEventListener(fallbackExecution = true)
    public void onChange(AgentsChangedEvent event) {
        refresh();
    }

    @Scheduled(fixedDelayString = "${agentgate.policy.refresh-interval-ms:5000}")
    public void refresh() {
        try {
            Map<String, AgentProfile> next = new HashMap<>();
            for (Agent a : repository.findAll()) {
                next.put(a.getClientId(), AgentProfile.of(a));
            }
            agents = Map.copyOf(next);
        } catch (RuntimeException e) {
            log.warn("Agent directory refresh failed, keeping {} cached agents: {}", agents.size(), e.getMessage());
        }
    }

    /** Published by AgentService after an agent is created or changed. */
    public record AgentsChangedEvent(String clientId) {
    }
}
