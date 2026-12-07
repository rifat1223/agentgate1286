package io.agentgate.gateway.policy;

import java.util.List;

/**
 * The outcome of evaluating a request. ruleId names the rule that decided it, or
 * "default-deny" / "fail-closed" for the built-in outcomes. The trace lists every rule looked
 * at, which the playground shows (FR9).
 */
public record PolicyDecision(boolean allowed, String ruleId, String reason, Integer policyVersion,
                             List<String> dryRunHits, List<TraceEntry> trace) {

    public static final String DEFAULT_DENY = "default-deny";
    public static final String FAIL_CLOSED = "fail-closed";

    public record TraceEntry(String ruleId, Effect effect, boolean matched, boolean dryRun, String detail) {
    }

    public PolicyDecision {
        dryRunHits = dryRunHits == null ? List.of() : List.copyOf(dryRunHits);
        trace = trace == null ? List.of() : List.copyOf(trace);
    }
}
