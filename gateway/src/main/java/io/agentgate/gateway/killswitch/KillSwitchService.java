package io.agentgate.gateway.killswitch;

import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import io.agentgate.gateway.alert.AlertService;
import io.agentgate.gateway.common.BadRequestException;
import io.agentgate.gateway.common.NotFoundException;

/**
 * Kill switch (FR8). Activation updates the in-memory list in the same request, so the very
 * next call is blocked ("instantly"), and publishes KillSwitchActivatedEvent so pending approvals
 * for the affected agent or tools are cancelled (Observer).
 */
@Service
public class KillSwitchService {

    private static final Logger log = LoggerFactory.getLogger(KillSwitchService.class);

    /** Published after a kill switch is committed. Listeners cancel matching pending approvals. */
    public record KillSwitchActivatedEvent(long id, KillSwitchScope scope, String target, String reason) {

        public boolean affects(String agentId, String toolName, boolean writeTool) {
            return switch (scope) {
                case AGENT -> target.equals(agentId);
                case TOOL -> target.equals(toolName);
                case ALL_WRITES -> writeTool;
            };
        }
    }

    private record Active(long id, KillSwitchScope scope, String target, String reason) {
    }

    private final KillSwitchRepository repository;
    private final ApplicationEventPublisher events;
    private final AlertService alerts;
    private volatile List<Active> active = List.of();

    public KillSwitchService(KillSwitchRepository repository, ApplicationEventPublisher events, AlertService alerts) {
        this.repository = repository;
        this.events = events;
        this.alerts = alerts;
    }

    /** Returns the reason if this call is blocked by an active kill switch. */
    public Optional<String> blockedReason(String agentId, String toolName, boolean writeTool) {
        for (Active a : active) {
            boolean hit = switch (a.scope()) {
                case AGENT -> a.target().equals(agentId);
                case TOOL -> a.target().equals(toolName);
                case ALL_WRITES -> writeTool;
            };
            if (hit) {
                return Optional.of("Kill switch #" + a.id() + " (" + a.scope() + (a.target().isEmpty() ? "" : " " + a.target())
                        + "): " + a.reason());
            }
        }
        return Optional.empty();
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public KillSwitch activate(KillSwitchScope scope, String target, String reason, String by) {
        if (scope != KillSwitchScope.ALL_WRITES && (target == null || target.isBlank())) {
            throw new BadRequestException("A target is required for scope " + scope);
        }
        KillSwitch ks = repository.save(new KillSwitch(scope, scope == KillSwitchScope.ALL_WRITES ? "" : target,
                reason == null || reason.isBlank() ? "no reason given" : reason, by));
        // Block immediately in this instance, before the transaction even commits.
        List<Active> next = new java.util.ArrayList<>(active);
        next.add(new Active(ks.getId(), ks.getScope(), ks.getTarget(), ks.getReason()));
        active = List.copyOf(next);
        events.publishEvent(new KillSwitchActivatedEvent(ks.getId(), ks.getScope(), ks.getTarget(), ks.getReason()));
        alerts.raise("kill_switch", scope + (ks.getTarget().isEmpty() ? "" : " " + ks.getTarget()),
                "Activated by " + by + ": " + ks.getReason());
        log.warn("Kill switch #{} activated: {} {} by {}", ks.getId(), scope, ks.getTarget(), by);
        return ks;
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public KillSwitch deactivate(long id, String by) {
        KillSwitch ks = repository.findById(id).orElseThrow(() -> new NotFoundException("No kill switch #" + id));
        ks.deactivate(by);
        active = active.stream().filter(a -> a.id() != id).toList();
        log.warn("Kill switch #{} deactivated by {}", id, by);
        return ks;
    }

    @Transactional(readOnly = true)
    public Page<KillSwitch> list(Boolean activeOnly, Pageable pageable) {
        return activeOnly == null ? repository.findAll(pageable) : repository.findByActive(activeOnly, pageable);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        refresh();
    }

    /** Reload after commit, in case a scheduled refresh ran between the save and the commit. */
    @TransactionalEventListener
    public void afterActivation(KillSwitchActivatedEvent event) {
        refresh();
    }

    @Scheduled(fixedDelayString = "${agentgate.policy.refresh-interval-ms:5000}")
    public void refresh() {
        try {
            active = repository.findByActiveTrue().stream()
                    .map(k -> new Active(k.getId(), k.getScope(), k.getTarget(), k.getReason())).toList();
        } catch (RuntimeException e) {
            log.warn("Kill switch refresh failed, keeping {} cached switches: {}", active.size(), e.getMessage());
        }
    }
}
