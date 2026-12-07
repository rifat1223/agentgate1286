package io.agentgate.gateway.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import io.agentgate.gateway.common.ConflictException;

class ApprovalStatusTest {

    private static ApprovalRequest pending() {
        return new ApprovalRequest("a1", "c1", "support-bot", "C1001", "issue_refund", true, "HIGH", "WAIT", "{}",
                Instant.now(), Instant.now().plusSeconds(120));
    }

    @Test
    void pendingCanBeApprovedThenExecuted() {
        ApprovalRequest r = pending();
        r.moveTo(ApprovalStatus.APPROVED, "approver", null, Instant.now());
        r.moveTo(ApprovalStatus.EXECUTED, "system", null, Instant.now());
        assertThat(r.getStatus()).isEqualTo(ApprovalStatus.EXECUTED);
        assertThat(r.getDecidedBy()).isEqualTo("approver");
    }

    @Test
    void expiredRequestCanNeverBeApproved() {
        ApprovalRequest r = pending();
        r.moveTo(ApprovalStatus.EXPIRED, "system", "timeout", Instant.now());
        assertThatThrownBy(() -> r.moveTo(ApprovalStatus.APPROVED, "late-approver", null, Instant.now()))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void cannotDecideTwice() {
        ApprovalRequest r = pending();
        r.moveTo(ApprovalStatus.REJECTED, "approver", null, Instant.now());
        assertThatThrownBy(() -> r.moveTo(ApprovalStatus.REJECTED, "other", null, Instant.now()))
                .isInstanceOf(ConflictException.class);
        assertThat(ApprovalStatus.REJECTED.isTerminal()).isTrue();
    }
}
