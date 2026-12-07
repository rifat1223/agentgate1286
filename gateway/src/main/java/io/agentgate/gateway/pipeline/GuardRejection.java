package io.agentgate.gateway.pipeline;

/**
 * Thrown by a guard to stop a call. The pipeline turns it into a clear error result for the agent
 * and an audit record.
 *
 * @param code     machine-readable reason, e.g. POLICY_DENIED, SCHEMA_INVALID, RATE_LIMITED
 * @param decision audit decision to record (BLOCKED, DENIED, HELD) or null to keep the current one
 * @param outcome  audit outcome (BLOCKED, REJECTED, EXPIRED, CANCELLED)
 */
public class GuardRejection extends RuntimeException {

    private final String code;
    private final String decision;
    private final String outcome;

    public GuardRejection(String code, String message, String decision, String outcome) {
        super(message, null, false, false); // no stack trace: this is a normal outcome, not a bug
        this.code = code;
        this.decision = decision;
        this.outcome = outcome;
    }

    public static GuardRejection blocked(String code, String message) {
        return new GuardRejection(code, message, "BLOCKED", "BLOCKED");
    }

    public String code() {
        return code;
    }

    public String decision() {
        return decision;
    }

    public String outcome() {
        return outcome;
    }
}
