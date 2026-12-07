package io.agentgate.gateway.policy;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.common.RiskLevel;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/** QA4: fail closed for medium/high risk, last-known policies for low risk for up to 5 minutes. */
class PolicyCacheFailSafeTest {

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-07T10:00:00Z");

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
        void advance(Duration d) { now = now.plus(d); }
    }

    static class FlakyStore implements PolicyStore {
        boolean down;
        final PolicySnapshot snapshot = PolicySnapshot.of(7, new PolicyDocument(null, List.of(
                new PolicyDocument.PolicyRule("allow-all", null, Effect.ALLOW, "*", "*", List.of(), 1, false))));

        @Override
        public Loaded load() {
            if (down) throw new IllegalStateException("connection refused");
            return new Loaded(Optional.of(snapshot), Optional.empty());
        }
    }

    private final MutableClock clock = new MutableClock();
    private final FlakyStore store = new FlakyStore();
    private PolicyCache cache;

    @BeforeEach
    void setUp() {
        AgentGateProperties props = new AgentGateProperties(null, new AgentGateProperties.Policy(5000, Duration.ofMinutes(5)),
                null, null, null, null, null, null);
        cache = new PolicyCache(store, clock, props, new SimpleMeterRegistry());
        cache.refresh();
    }

    private PolicyRequest request(RiskLevel risk) {
        return new PolicyRequest("a", null, "t", risk, Map.of());
    }

    @Test
    void allowsEverythingWhileStoreIsUp() {
        assertThat(cache.decide(request(RiskLevel.HIGH)).allowed()).isTrue();
    }

    @Test
    void mediumAndHighFailClosedAtOnceWhenStoreIsDown() {
        store.down = true;
        cache.refresh();
        assertThat(cache.decide(request(RiskLevel.MEDIUM)).ruleId()).isEqualTo(PolicyDecision.FAIL_CLOSED);
        assertThat(cache.decide(request(RiskLevel.HIGH)).allowed()).isFalse();
    }

    @Test
    void lowRiskKeepsWorkingForFiveMinutesThenFailsClosed() {
        store.down = true;
        cache.refresh();
        clock.advance(Duration.ofMinutes(4).plusSeconds(59));
        assertThat(cache.decide(request(RiskLevel.LOW)).allowed()).isTrue();
        clock.advance(Duration.ofSeconds(2));
        assertThat(cache.decide(request(RiskLevel.LOW)).allowed()).isFalse();
    }

    @Test
    void recoversWhenStoreComesBack() {
        store.down = true;
        cache.refresh();
        store.down = false;
        cache.refresh();
        assertThat(cache.storeReachable()).isTrue();
        assertThat(cache.decide(request(RiskLevel.HIGH)).allowed()).isTrue();
    }
}
