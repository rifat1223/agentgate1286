package io.agentgate.gateway.common;

import java.time.Duration;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Typed, validated configuration for the whole gateway (C2). Values come from application.yaml,
 * profiles and environment variables; secrets have no defaults outside the dev/demo profiles.
 */
@Validated
@ConfigurationProperties("agentgate")
public record AgentGateProperties(
        @Valid @DefaultValue Security security,
        @Valid @DefaultValue Policy policy,
        @Valid @DefaultValue Approval approval,
        @Valid @DefaultValue Limits limits,
        @Valid @DefaultValue Guards guards,
        @Valid @DefaultValue Webhook webhook,
        @Valid @DefaultValue Audit audit,
        @Valid @DefaultValue Downstream downstream) {

    public record Security(
            @NotBlank @DefaultValue("agentgate") String issuer,
            @NotNull @DefaultValue("15m") Duration tokenTtl,
            @DefaultValue("") String keyFile,
            @NotBlank @DefaultValue("admin") String adminUser,
            @NotBlank String adminPassword,
            @NotBlank @DefaultValue("approver") String approverUser,
            @NotBlank String approverPassword,
            @NotBlank @DefaultValue("auditor") String auditorUser,
            @NotBlank String auditorPassword) {
    }

    /** FR3 and QA4: how often policies reload and how long low-risk tools may run on stale ones. */
    public record Policy(
            @Min(500) @DefaultValue("5000") long refreshIntervalMs,
            @NotNull @DefaultValue("5m") Duration lowRiskGrace) {
    }

    public record Approval(
            @NotNull @DefaultValue("120s") Duration timeout,
            @NotBlank @DefaultValue("http://localhost:8080") String publicBaseUrl) {
    }

    /** FR6 defaults; agents and tools can override them individually. */
    public record Limits(
            @Min(1) @DefaultValue("50") int agentRatePerSecond,
            @Min(1) @DefaultValue("500") int toolRatePerSecond,
            @Min(1) @DefaultValue("100000") long agentDailyQuota,
            @Min(1) @DefaultValue("1000000") long toolDailyQuota,
            @Min(1) @DefaultValue("20") int writeCapPerHour) {
    }

    /** FR5. Each redaction rule: a name, a regex and the clearance needed to see the raw value. */
    public record Guards(
            @Min(256) @DefaultValue("20000") int maxResultChars,
            @Valid List<RedactionRule> redaction) {

        public Guards {
            redaction = redaction == null ? List.of() : List.copyOf(redaction);
        }
    }

    public record RedactionRule(@NotBlank String name, @NotBlank String pattern, @NotNull Clearance minClearance) {
    }

    public record Webhook(@DefaultValue("") String url, @NotBlank String secret) {
    }

    public record Audit(
            @NotBlank @DefaultValue("./data/audit-spool.ndjson") String spoolFile,
            @Min(1) @DefaultValue("500") int batchSize,
            @Min(1000) @DefaultValue("300000") long checkpointIntervalMs) {
    }

    /** FR10: timeouts and circuit breaker settings for downstream tools. */
    public record Downstream(
            @NotNull @DefaultValue("5s") Duration defaultTimeout,
            @Min(1) @DefaultValue("50") int failureRateThreshold,
            @Min(2) @DefaultValue("10") int slidingWindowSize,
            @Min(1) @DefaultValue("5") int minimumCalls,
            @NotNull @DefaultValue("15s") Duration openStateWait) {
    }
}
