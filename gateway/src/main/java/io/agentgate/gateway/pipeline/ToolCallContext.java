package io.agentgate.gateway.pipeline;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.Authentication;

import io.agentgate.gateway.identity.AgentProfile;
import io.agentgate.gateway.policy.PolicyDecision;
import io.agentgate.gateway.registry.ToolDefinition;

/**
 * Everything known about one tool call as it moves through the guard chain. Guards read it and
 * add what they learned (policy decision, approval, timings) for the audit record.
 * One instance per call; only touched by one thread at a time.
 */
public class ToolCallContext {

    private final String callId = UUID.randomUUID().toString();
    private final Instant startedAt = Instant.now();
    private final long startNanos = System.nanoTime();
    private final AgentProfile agent;
    private final String agentId;
    private final String userId;
    private final String requestedTool;
    private final ToolDefinition tool;
    private final ApprovalMode mode;
    private final Authentication authentication;
    private Map<String, Object> arguments;

    private long downstreamNanos;
    private long approvalWaitNanos;
    private boolean downstreamFailed;
    private boolean pending;
    private String decision = "BLOCKED";
    private PolicyDecision policy;
    private String dryRunNote;
    private String approvalId;
    private String approver;

    public ToolCallContext(AgentProfile agent, String agentId, String userId, String requestedTool, ToolDefinition tool,
                           Map<String, Object> arguments, ApprovalMode mode, Authentication authentication) {
        this.agent = agent;
        this.agentId = agentId;
        this.userId = userId == null || userId.isBlank() ? null : userId;
        this.requestedTool = requestedTool;
        this.tool = tool;
        this.arguments = arguments == null ? Map.of() : arguments;
        this.mode = mode;
        this.authentication = authentication;
    }

    public String callId() { return callId; }
    public Instant startedAt() { return startedAt; }
    public long startNanos() { return startNanos; }
    public AgentProfile agent() { return agent; }
    public String agentId() { return agentId; }
    public String userId() { return userId; }
    public String toolName() { return tool != null ? tool.name() : requestedTool; }
    public ToolDefinition tool() { return tool; }
    public ApprovalMode mode() { return mode; }
    public Authentication authentication() { return authentication; }
    public Map<String, Object> arguments() { return arguments; }
    public void replaceArguments(Map<String, Object> arguments) { this.arguments = arguments; }

    public long downstreamNanos() { return downstreamNanos; }
    public void addDownstreamNanos(long nanos) { this.downstreamNanos += nanos; }
    public long approvalWaitNanos() { return approvalWaitNanos; }
    public void addApprovalWaitNanos(long nanos) { this.approvalWaitNanos += nanos; }
    public boolean downstreamFailed() { return downstreamFailed; }
    public void markDownstreamFailed() { this.downstreamFailed = true; }
    public boolean pending() { return pending; }
    public void setPending(boolean pending) { this.pending = pending; }
    public String decision() { return decision; }
    public void setDecision(String decision) { this.decision = decision; }
    public PolicyDecision policy() { return policy; }
    public void setPolicy(PolicyDecision policy) { this.policy = policy; }
    public String dryRunNote() { return dryRunNote; }
    public void addDryRunNote(String note) { this.dryRunNote = dryRunNote == null ? note : dryRunNote + "; " + note; }
    public String approvalId() { return approvalId; }
    public void setApprovalId(String approvalId) { this.approvalId = approvalId; }
    public String approver() { return approver; }
    public void setApprover(String approver) { this.approver = approver; }
}
