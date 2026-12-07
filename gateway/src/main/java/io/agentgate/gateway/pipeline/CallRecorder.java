package io.agentgate.gateway.pipeline;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import io.agentgate.gateway.audit.AuditEntry;
import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.guard.Redactor;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Turns a finished (or held) call into an audit event and metrics. Used by the pipeline for every
 * call and by the approval guard when an async call finishes later.
 */
@Component
public class CallRecorder {

    /** What the agent sees, plus numbers the transport adds to the response. */
    public record Recorded(String outcome, long latencyMs, long overheadMs) {
    }

    private final ApplicationEventPublisher events;
    private final Redactor redactor;
    private final MeterRegistry meters;

    public CallRecorder(ApplicationEventPublisher events, Redactor redactor, MeterRegistry meters) {
        this.events = events;
        this.redactor = redactor;
        this.meters = meters;
    }

    @SuppressWarnings("unchecked")
    public Recorded record(ToolCallContext ctx, ToolResult result, RuntimeException error) {
        long totalNanos = System.nanoTime() - ctx.startNanos();
        long overheadNanos = Math.max(0, totalNanos - ctx.downstreamNanos() - ctx.approvalWaitNanos());

        String decision = ctx.decision();
        String outcome;
        String reasonCode = null;
        String message = null;
        if (error instanceof GuardRejection g) {
            if (g.decision() != null) decision = g.decision();
            outcome = g.outcome();
            reasonCode = g.code();
            message = g.getMessage();
        } else if (error != null) {
            outcome = "INTERNAL_ERROR";
            reasonCode = error.getClass().getSimpleName();
            message = error.getMessage();
        } else if (ctx.pending()) {
            outcome = "PENDING";
            reasonCode = "PENDING_APPROVAL";
        } else if (ctx.downstreamFailed()) {
            outcome = "DOWNSTREAM_ERROR";
            message = result == null ? null : abbreviate(result.allText());
        } else {
            outcome = result != null && result.isError() ? "TOOL_ERROR" : "SUCCESS";
            if (result != null && result.isError()) message = abbreviate(result.allText());
        }

        Map<String, Object> args = (Map<String, Object>) redactor.redactForAudit(ctx.arguments());
        AuditEntry entry = new AuditEntry(Instant.now(), ctx.callId(), ctx.agentId(), ctx.userId(), ctx.toolName(), args,
                decision, ctx.policy() == null ? null : ctx.policy().ruleId(),
                ctx.policy() == null ? null : ctx.policy().policyVersion(), ctx.dryRunNote(), ctx.approvalId(),
                ctx.approver(), outcome, reasonCode, message, TimeUnit.NANOSECONDS.toMillis(totalNanos),
                TimeUnit.NANOSECONDS.toMillis(overheadNanos), MDC.get("traceId"));
        events.publishEvent(entry);

        String tool = ctx.tool() == null ? "unknown" : ctx.toolName();
        meters.counter("agentgate.calls", "tool", tool, "outcome", outcome).increment();
        if (!ctx.pending() && ctx.approvalWaitNanos() == 0) {
            Timer.builder("agentgate.gateway.overhead").description("Time the gateway adds to a call (QA2)")
                    .publishPercentiles(0.5, 0.95, 0.99).register(meters).record(overheadNanos, TimeUnit.NANOSECONDS);
        }
        return new Recorded(outcome, TimeUnit.NANOSECONDS.toMillis(totalNanos),
                TimeUnit.NANOSECONDS.toMillis(overheadNanos));
    }

    private static String abbreviate(String s) {
        return s == null || s.length() <= 300 ? s : s.substring(0, 300) + "...";
    }
}
