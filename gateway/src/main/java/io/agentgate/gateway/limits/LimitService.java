package io.agentgate.gateway.limits;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import io.agentgate.gateway.alert.AlertService;
import io.agentgate.gateway.common.AgentGateProperties;

/**
 * Rate limits, daily quotas and the blast-radius cap (FR6). Counters live in memory: one gateway
 * instance is the deployment target (ADR-0007). A breach blocks the call and raises an alert.
 */
@Service
public class LimitService {

    /** Limits that apply to one call; null values fall back to the configured defaults. */
    public record LimitRequest(String agentId, String toolName, boolean writeTool,
                               Integer agentRatePerSecond, Long agentDailyQuota, Integer agentWriteCapPerHour,
                               Integer toolRatePerSecond, Long toolDailyQuota) {
    }

    public record Verdict(boolean allowed, String code, String reason) {
        static final Verdict OK = new Verdict(true, null, null);
    }

    private final AgentGateProperties.Limits defaults;
    private final AlertService alerts;
    private final Clock clock;
    private final LongSupplier nanoTime;

    private final Map<String, TokenBucket> buckets = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> daily = new ConcurrentHashMap<>();
    private final Map<String, SlidingWindowCounter> writes = new ConcurrentHashMap<>();
    private volatile LocalDate day;

    @Autowired
    public LimitService(AgentGateProperties props, AlertService alerts, Clock clock) {
        this(props.limits(), alerts, clock, System::nanoTime);
    }

    LimitService(AgentGateProperties.Limits defaults, AlertService alerts, Clock clock, LongSupplier nanoTime) {
        this.defaults = defaults;
        this.alerts = alerts;
        this.clock = clock;
        this.nanoTime = nanoTime;
        this.day = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    }

    public Verdict check(LimitRequest r) {
        Instant now = clock.instant();
        long nanos = nanoTime.getAsLong();
        rollDay(now);

        int agentRate = r.agentRatePerSecond() != null ? r.agentRatePerSecond() : defaults.agentRatePerSecond();
        if (!bucket("agent:" + r.agentId(), agentRate, nanos).tryConsume(nanos)) {
            return breach("rate_limit", "agent " + r.agentId(), "RATE_LIMITED",
                    "Agent rate limit of " + agentRate + " calls/second exceeded");
        }
        int toolRate = r.toolRatePerSecond() != null ? r.toolRatePerSecond() : defaults.toolRatePerSecond();
        if (!bucket("tool:" + r.toolName(), toolRate, nanos).tryConsume(nanos)) {
            return breach("rate_limit", "tool " + r.toolName(), "RATE_LIMITED",
                    "Tool rate limit of " + toolRate + " calls/second exceeded");
        }
        long agentQuota = r.agentDailyQuota() != null ? r.agentDailyQuota() : defaults.agentDailyQuota();
        AtomicLong agentCount = daily.computeIfAbsent("agent:" + r.agentId(), k -> new AtomicLong());
        if (agentCount.get() >= agentQuota) {
            return breach("quota", "agent " + r.agentId(), "QUOTA_EXCEEDED",
                    "Agent daily quota of " + agentQuota + " calls used up");
        }
        long toolQuota = r.toolDailyQuota() != null ? r.toolDailyQuota() : defaults.toolDailyQuota();
        AtomicLong toolCount = daily.computeIfAbsent("tool:" + r.toolName(), k -> new AtomicLong());
        if (toolCount.get() >= toolQuota) {
            return breach("quota", "tool " + r.toolName(), "QUOTA_EXCEEDED",
                    "Tool daily quota of " + toolQuota + " calls used up");
        }
        if (r.writeTool()) {
            int cap = r.agentWriteCapPerHour() != null ? r.agentWriteCapPerHour() : defaults.writeCapPerHour();
            SlidingWindowCounter window = writes.computeIfAbsent(r.agentId(),
                    k -> new SlidingWindowCounter(Duration.ofHours(1)));
            if (!window.tryRecord(now, cap)) {
                return breach("blast_radius", "agent " + r.agentId(), "BLAST_RADIUS",
                        "Blast-radius cap of " + cap + " write calls per hour reached; further writes are blocked");
            }
        }
        agentCount.incrementAndGet();
        toolCount.incrementAndGet();
        return Verdict.OK;
    }

    /** Current usage, shown on the admin API. */
    public Map<String, Object> usage(String agentId) {
        Map<String, Object> out = new LinkedHashMap<>();
        AtomicLong calls = daily.get("agent:" + agentId);
        out.put("agent", agentId);
        out.put("day", day.toString());
        out.put("callsToday", calls == null ? 0 : calls.get());
        SlidingWindowCounter w = writes.get(agentId);
        out.put("writesLastHour", w == null ? 0 : w.count(clock.instant()));
        return out;
    }

    private TokenBucket bucket(String key, int rate, long nanos) {
        TokenBucket b = buckets.get(key);
        if (b == null || b.capacity() != rate) { // limit changed: start a new bucket
            b = new TokenBucket(rate, nanos);
            buckets.put(key, b);
        }
        return b;
    }

    private void rollDay(Instant now) {
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        if (!today.equals(day)) {
            synchronized (this) {
                if (!today.equals(day)) {
                    daily.clear();
                    day = today;
                }
            }
        }
    }

    private Verdict breach(String alertType, String subject, String code, String reason) {
        alerts.raise(alertType, subject, reason);
        return new Verdict(false, code, reason);
    }
}
