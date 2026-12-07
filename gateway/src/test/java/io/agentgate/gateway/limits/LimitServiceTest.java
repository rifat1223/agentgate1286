package io.agentgate.gateway.limits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import io.agentgate.gateway.alert.AlertService;
import io.agentgate.gateway.common.AgentGateProperties;

class LimitServiceTest {

    private final AlertService alerts = mock(AlertService.class);
    private final AtomicLong nanos = new AtomicLong(0);
    private final AgentGateProperties.Limits defaults = new AgentGateProperties.Limits(5, 1000, 1000, 100000, 3);
    private final LimitService limits = new LimitService(defaults, alerts,
            Clock.fixed(Instant.parse("2026-12-07T10:00:00Z"), ZoneOffset.UTC), nanos::get);

    private LimitService.LimitRequest read(String agent) {
        return new LimitService.LimitRequest(agent, "get_order", false, null, null, null, null, null);
    }

    private LimitService.LimitRequest write(String agent) {
        return new LimitService.LimitRequest(agent, "send_message", true, null, null, null, null, null);
    }

    @Test
    void agentRateLimitBlocksBurstAndRefills() {
        for (int i = 0; i < 5; i++) assertThat(limits.check(read("a")).allowed()).isTrue();
        LimitService.Verdict sixth = limits.check(read("a"));
        assertThat(sixth.allowed()).isFalse();
        assertThat(sixth.code()).isEqualTo("RATE_LIMITED");
        verify(alerts).raise(eq("rate_limit"), anyString(), anyString());
        nanos.addAndGet(1_000_000_000L); // one second later the bucket is full again
        assertThat(limits.check(read("a")).allowed()).isTrue();
    }

    @Test
    void blastRadiusCapBlocksFourthWriteInAnHour() {
        for (int i = 0; i < 3; i++) {
            nanos.addAndGet(1_000_000_000L);
            assertThat(limits.check(write("b")).allowed()).isTrue();
        }
        nanos.addAndGet(1_000_000_000L);
        LimitService.Verdict v = limits.check(write("b"));
        assertThat(v.allowed()).isFalse();
        assertThat(v.code()).isEqualTo("BLAST_RADIUS");
        // reads are not writes and still pass
        assertThat(limits.check(read("b")).allowed()).isTrue();
    }

    @Test
    void perAgentOverrideWins() {
        LimitService.LimitRequest r = new LimitService.LimitRequest("c", "send_message", true, 100, null, 1, null, null);
        assertThat(limits.check(r).allowed()).isTrue();
        assertThat(limits.check(r).code()).isEqualTo("BLAST_RADIUS");
    }

    @Test
    void dailyQuotaIsEnforced() {
        LimitService.LimitRequest r = new LimitService.LimitRequest("d", "get_order", false, 1000, 2L, null, null, null);
        assertThat(limits.check(r).allowed()).isTrue();
        assertThat(limits.check(r).allowed()).isTrue();
        assertThat(limits.check(r).code()).isEqualTo("QUOTA_EXCEEDED");
    }
}
