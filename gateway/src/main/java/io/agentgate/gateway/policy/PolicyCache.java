package io.agentgate.gateway.policy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.common.RiskLevel;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Holds the policies every call is checked against.
 * <ul>
 * <li>FR3: reloads every refresh interval (default 5 s) and right after an activation commits,
 *     so a new version takes effect well within 10 seconds, with no restart.</li>
 * <li>QA4: if the store cannot be reached, MEDIUM and HIGH risk calls fail closed at once, while
 *     LOW risk calls keep using the last good policies for the grace period (default 5 min).</li>
 * </ul>
 */
@Component
public class PolicyCache {

    private static final Logger log = LoggerFactory.getLogger(PolicyCache.class);

    /** Published by PolicyService when a version becomes active or shadow. */
    public record PolicyActivatedEvent(int version, PolicyStatus status) {
    }

    private record State(PolicySnapshot active, PolicySnapshot shadow, Instant lastSuccess, boolean storeReachable) {
    }

    private final PolicyStore store;
    private final Clock clock;
    private final Duration lowRiskGrace;
    private volatile State state;

    public PolicyCache(PolicyStore store, Clock clock, AgentGateProperties props, MeterRegistry meters) {
        this.store = store;
        this.clock = clock;
        this.lowRiskGrace = props.policy().lowRiskGrace();
        this.state = new State(null, null, null, false);
        Gauge.builder("agentgate.policy.store.reachable", this, c -> c.state.storeReachable() ? 1 : 0).register(meters);
        Gauge.builder("agentgate.policy.active.version", this,
                c -> c.state.active() == null ? 0 : c.state.active().version()).register(meters);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        refresh();
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onActivated(PolicyActivatedEvent event) {
        refresh();
    }

    @Scheduled(fixedDelayString = "${agentgate.policy.refresh-interval-ms:5000}")
    public void refresh() {
        State previous = state;
        try {
            PolicyStore.Loaded loaded = store.load();
            state = new State(loaded.active().orElse(null), loaded.shadow().orElse(null), clock.instant(), true);
            if (!previous.storeReachable()) log.info("Policy store reachable; active version {}", activeVersion());
        } catch (RuntimeException e) {
            state = new State(previous.active(), previous.shadow(), previous.lastSuccess(), false);
            if (previous.storeReachable()) {
                log.error("Policy store unreachable; MEDIUM/HIGH tools now fail closed: {}", e.getMessage());
            }
        }
    }

    /** Decides a call with the active policies, applying the fail-safe rules when the store is down. */
    public PolicyDecision decide(PolicyRequest request) {
        State s = state;
        if (!s.storeReachable()) {
            if (request.riskLevel() != RiskLevel.LOW) {
                return failClosed("Policy store unreachable: " + request.riskLevel() + " risk tools fail closed");
            }
            if (s.lastSuccess() == null || s.active() == null
                    || Duration.between(s.lastSuccess(), clock.instant()).compareTo(lowRiskGrace) > 0) {
                return failClosed("Policy store unreachable for longer than the " + lowRiskGrace.toMinutes()
                        + "-minute grace period");
            }
        }
        return PolicyEngine.evaluate(s.active(), request, false);
    }

    /** Evaluates the shadow (dry-run) version, if there is one. */
    public Optional<PolicyDecision> decideShadow(PolicyRequest request) {
        PolicySnapshot shadow = state.shadow();
        return shadow == null ? Optional.empty() : Optional.of(PolicyEngine.evaluate(shadow, request, false));
    }

    public boolean couldAllow(String agentId, String toolName) {
        return PolicyEngine.couldAllow(state.active(), agentId, toolName);
    }

    public boolean storeReachable() {
        return state.storeReachable();
    }

    public Integer activeVersion() {
        PolicySnapshot active = state.active();
        return active == null ? null : active.version();
    }

    private PolicyDecision failClosed(String reason) {
        return new PolicyDecision(false, PolicyDecision.FAIL_CLOSED, reason, activeVersion(), null, null);
    }
}
