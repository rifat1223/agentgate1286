package io.agentgate.gateway.approval;

import java.util.EnumSet;
import java.util.Set;

/**
 * Approval lifecycle as a state machine (State pattern, FR4). Each state lists the states it may
 * move to; any other move is refused, so an expired request can never be approved later and a
 * request can never be decided twice.
 *
 * <pre>
 * PENDING --approve--> APPROVED --forwarded--> EXECUTED | FAILED
 *    |----reject----> REJECTED
 *    |----timeout---> EXPIRED
 *    `--kill switch-> CANCELLED
 * </pre>
 */
public enum ApprovalStatus {
    PENDING, APPROVED, REJECTED, EXPIRED, CANCELLED, EXECUTED, FAILED;

    public Set<ApprovalStatus> next() {
        return switch (this) {
            case PENDING -> EnumSet.of(APPROVED, REJECTED, EXPIRED, CANCELLED);
            case APPROVED -> EnumSet.of(EXECUTED, FAILED, CANCELLED);
            default -> EnumSet.noneOf(ApprovalStatus.class);
        };
    }

    public boolean canMoveTo(ApprovalStatus target) {
        return next().contains(target);
    }

    public boolean isTerminal() {
        return next().isEmpty();
    }
}
