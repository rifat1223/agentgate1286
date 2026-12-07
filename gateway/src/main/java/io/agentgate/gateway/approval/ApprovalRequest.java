package io.agentgate.gateway.approval;

import java.time.Instant;

import io.agentgate.gateway.common.ConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** A held high-risk call waiting for a human (FR4). @Version stops two approvers deciding at once. */
@Entity
@Table(name = "approvals")
public class ApprovalRequest {

    @Id
    private String id;
    private String callId;
    private String agentId;
    private String userId;
    private String toolName;
    private boolean writeTool;
    private String riskLevel;
    private String mode;

    @Column(columnDefinition = "text")
    private String argumentsJson;

    @Column(columnDefinition = "text")
    private String editedArgumentsJson;

    @Enumerated(EnumType.STRING)
    private ApprovalStatus status;

    private String decidedBy;
    private String decisionNote;
    private Instant createdAt;
    private Instant expiresAt;
    private Instant decidedAt;

    @Column(columnDefinition = "text")
    private String resultText;

    private boolean resultIsError;

    @Version
    private long version;

    protected ApprovalRequest() {
    }

    public ApprovalRequest(String id, String callId, String agentId, String userId, String toolName, boolean writeTool,
                           String riskLevel, String mode, String argumentsJson, Instant createdAt, Instant expiresAt) {
        this.id = id;
        this.callId = callId;
        this.agentId = agentId;
        this.userId = userId;
        this.toolName = toolName;
        this.writeTool = writeTool;
        this.riskLevel = riskLevel;
        this.mode = mode;
        this.argumentsJson = argumentsJson;
        this.status = ApprovalStatus.PENDING;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    /** The only way to change status: enforces the state machine. */
    public void moveTo(ApprovalStatus target, String by, String note, Instant at) {
        if (!status.canMoveTo(target)) {
            throw new ConflictException("Approval " + id + " is " + status + " and cannot become " + target);
        }
        this.status = target;
        if (target == ApprovalStatus.APPROVED || target == ApprovalStatus.REJECTED
                || target == ApprovalStatus.EXPIRED || target == ApprovalStatus.CANCELLED) {
            this.decidedBy = by;
            this.decisionNote = note;
            this.decidedAt = at;
        }
    }

    public void setEditedArgumentsJson(String editedArgumentsJson) { this.editedArgumentsJson = editedArgumentsJson; }

    public void recordResult(String text, boolean isError) {
        this.resultText = text;
        this.resultIsError = isError;
    }

    public String getId() { return id; }
    public String getCallId() { return callId; }
    public String getAgentId() { return agentId; }
    public String getUserId() { return userId; }
    public String getToolName() { return toolName; }
    public boolean isWriteTool() { return writeTool; }
    public String getRiskLevel() { return riskLevel; }
    public String getMode() { return mode; }
    public String getArgumentsJson() { return argumentsJson; }
    public String getEditedArgumentsJson() { return editedArgumentsJson; }
    public ApprovalStatus getStatus() { return status; }
    public String getDecidedBy() { return decidedBy; }
    public String getDecisionNote() { return decisionNote; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getDecidedAt() { return decidedAt; }
    public String getResultText() { return resultText; }
    public boolean isResultIsError() { return resultIsError; }
}
