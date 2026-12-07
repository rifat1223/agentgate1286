package io.agentgate.gateway.policy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Pure, stateless policy evaluation (no Spring, no I/O), so it is fast and easy to unit test.
 * Rules are tried in priority order and the first non-dry-run rule that matches decides.
 * Dry-run rules that match are reported in dryRunHits but never decide. No match means deny.
 */
public final class PolicyEngine {

    private static final Map<String, Pattern> GLOBS = new ConcurrentHashMap<>();

    private PolicyEngine() {
    }

    public static PolicyDecision evaluate(PolicySnapshot snapshot, PolicyRequest request, boolean withTrace) {
        if (snapshot == null) {
            return new PolicyDecision(false, PolicyDecision.DEFAULT_DENY, "No active policy version", null, null, null);
        }
        List<String> dryRunHits = new ArrayList<>();
        List<PolicyDecision.TraceEntry> trace = withTrace ? new ArrayList<>() : null;
        for (PolicyDocument.PolicyRule rule : snapshot.orderedRules()) {
            String mismatch = mismatch(rule, request);
            boolean matched = mismatch == null;
            if (trace != null) {
                trace.add(new PolicyDecision.TraceEntry(rule.id(), rule.effect(), matched, rule.dryRun(),
                        matched ? "all conditions met" : mismatch));
            }
            if (!matched) continue;
            if (rule.dryRun()) {
                dryRunHits.add(rule.id() + ":" + rule.effect());
                continue;
            }
            boolean allowed = rule.effect() == Effect.ALLOW;
            String reason = (allowed ? "Allowed by rule " : "Denied by rule ") + rule.id()
                    + (rule.description() == null ? "" : " (" + rule.description() + ")");
            return new PolicyDecision(allowed, rule.id(), reason, snapshot.version(), dryRunHits, trace);
        }
        return new PolicyDecision(false, PolicyDecision.DEFAULT_DENY,
                "No rule allows agent '" + request.agentId() + "' to call '" + request.toolName() + "' with these arguments",
                snapshot.version(), dryRunHits, trace);
    }

    /** True if some live ALLOW rule could apply to this agent and tool (used to filter tools/list). */
    public static boolean couldAllow(PolicySnapshot snapshot, String agentId, String toolName) {
        if (snapshot == null) return false;
        for (PolicyDocument.PolicyRule rule : snapshot.orderedRules()) {
            if (rule.dryRun() || !glob(rule.agent(), agentId) || !glob(rule.tool(), toolName)) continue;
            if (rule.effect() == Effect.ALLOW) return true;
            if (rule.conditions().isEmpty()) return false; // unconditional deny comes first
        }
        return false;
    }

    /** Returns null when the rule matches, otherwise a short explanation of the first mismatch. */
    static String mismatch(PolicyDocument.PolicyRule rule, PolicyRequest request) {
        if (!glob(rule.agent(), request.agentId())) return "agent does not match '" + rule.agent() + "'";
        if (!glob(rule.tool(), request.toolName())) return "tool does not match '" + rule.tool() + "'";
        for (PolicyDocument.Condition c : rule.conditions()) {
            Object actual = lookup(request.arguments(), c.arg());
            Object expected = substitute(c.value(), request);
            if (!c.op().test(actual, expected, request.userId())) {
                return "condition failed: " + c.arg() + " " + c.op() + (expected == null ? "" : " " + expected)
                        + " (actual: " + describe(actual) + ")";
            }
        }
        return null;
    }

    static boolean glob(String pattern, String value) {
        if (value == null) return false;
        if ("*".equals(pattern)) return true;
        if (!pattern.contains("*")) return pattern.equals(value);
        Pattern p = GLOBS.computeIfAbsent(pattern, g -> {
            StringBuilder regex = new StringBuilder();
            for (String part : g.split("\\*", -1)) {
                if (!regex.isEmpty()) regex.append(".*");
                regex.append(Pattern.quote(part));
            }
            return Pattern.compile(regex.toString());
        });
        return p.matcher(value).matches();
    }

    @SuppressWarnings("unchecked")
    static Object lookup(Map<String, Object> args, String path) {
        Object current = args;
        for (String part : path.split("\\.")) {
            if (!(current instanceof Map<?, ?> m)) return null;
            current = ((Map<String, Object>) m).get(part);
        }
        return current;
    }

    private static Object substitute(Object value, PolicyRequest request) {
        if (value instanceof String s) {
            if ("${user}".equals(s)) return request.userId();
            if ("${agent}".equals(s)) return request.agentId();
        }
        return value;
    }

    private static String describe(Object actual) {
        if (actual == null) return "missing";
        String s = String.valueOf(actual);
        return s.length() > 40 ? s.substring(0, 40) + "..." : s;
    }
}
