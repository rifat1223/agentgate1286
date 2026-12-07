package io.agentgate.gateway.health;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.AgentGateProperties;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * One circuit breaker per tool (FR10). While a breaker is OPEN the tool is hidden from agents'
 * tool lists and calls fail fast; after the wait it moves to HALF_OPEN by itself, lets a few
 * trial calls through and closes again when they succeed.
 */
@Component
public class ToolHealth {

    private static final Logger log = LoggerFactory.getLogger(ToolHealth.class);

    public record ToolHealthStatus(String tool, String state, float failureRatePercent, int bufferedCalls,
                                   int failedCalls, long notPermittedCalls) {
    }

    private final CircuitBreakerRegistry registry;

    public ToolHealth(AgentGateProperties props, MeterRegistry meterRegistry) {
        AgentGateProperties.Downstream d = props.downstream();
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .failureRateThreshold(d.failureRateThreshold())
                .slidingWindowSize(d.slidingWindowSize())
                .minimumNumberOfCalls(d.minimumCalls())
                .waitDurationInOpenState(d.openStateWait())
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .permittedNumberOfCallsInHalfOpenState(2)
                .build();
        this.registry = CircuitBreakerRegistry.of(config);
        registry.getEventPublisher().onEntryAdded(added -> added.getAddedEntry().getEventPublisher()
                .onStateTransition(e -> log.warn("Tool {} circuit {}", e.getCircuitBreakerName(),
                        e.getStateTransition())));
        TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry).bindTo(meterRegistry);
    }

    /** Runs the call through the tool's breaker. Throws CallNotPermittedException when open. */
    public <T> T execute(String tool, Supplier<T> call) {
        return breaker(tool).executeSupplier(call);
    }

    public boolean isAvailable(String tool) {
        CircuitBreaker.State state = breaker(tool).getState();
        return state != CircuitBreaker.State.OPEN && state != CircuitBreaker.State.FORCED_OPEN;
    }

    public void reset(String tool) {
        breaker(tool).reset();
        log.info("Circuit breaker for {} reset by an administrator", tool);
    }

    public List<ToolHealthStatus> snapshot() {
        List<ToolHealthStatus> out = new ArrayList<>();
        for (CircuitBreaker cb : registry.getAllCircuitBreakers()) {
            CircuitBreaker.Metrics m = cb.getMetrics();
            out.add(new ToolHealthStatus(cb.getName(), cb.getState().name(), m.getFailureRate(),
                    m.getNumberOfBufferedCalls(), m.getNumberOfFailedCalls(), m.getNumberOfNotPermittedCalls()));
        }
        out.sort(Comparator.comparing(ToolHealthStatus::tool));
        return out;
    }

    private CircuitBreaker breaker(String tool) {
        return registry.circuitBreaker(tool);
    }
}
