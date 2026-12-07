package io.agentgate.gateway.approval;

import java.util.Map;

/** What the waiting call learns when a human (or the timeout, or a kill switch) decides. */
public record ApprovalOutcome(String approvalId, ApprovalStatus status, Map<String, Object> editedArguments,
                              String decidedBy, String note) {

    public boolean approved() {
        return status == ApprovalStatus.APPROVED;
    }
}
