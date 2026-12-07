package io.agentgate.gateway.pipeline;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import io.agentgate.gateway.approval.ApprovalOutcome;
import io.agentgate.gateway.approval.ApprovalService;
import io.agentgate.gateway.approval.ApprovalStatus;
import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.common.RiskLevel;
import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.guard.SchemaValidator;
import io.agentgate.gateway.policy.PolicyCache;
import io.agentgate.gateway.policy.PolicyDecision;
import io.agentgate.gateway.policy.PolicyRequest;

/**
 * Holds every call to a HIGH-risk tool for a human (FR4).
 * In WAIT mode the agent's request stays open until the decision; in ASYNC mode the agent gets
 * PENDING_APPROVAL straight away and the rest of the chain is kept as a deferred command that runs
 * when the request is approved. Edited arguments are re-checked against the schema and the policy,
 * so an approver cannot accidentally approve something the policy forbids.
 */
@Component
@Order(600)
public class ApprovalGuard implements ToolCallInterceptor {

    private static final Logger log = LoggerFactory.getLogger(ApprovalGuard.class);

    private final ApprovalService approvals;
    private final SchemaValidator schemaValidator;
    private final PolicyCache policies;
    private final CallRecorder recorder;
    private final Duration timeout;
    private final ExecutorService deferred = Executors.newVirtualThreadPerTaskExecutor();

    public ApprovalGuard(ApprovalService approvals, SchemaValidator schemaValidator, PolicyCache policies,
                         CallRecorder recorder, AgentGateProperties props) {
        this.approvals = approvals;
        this.schemaValidator = schemaValidator;
        this.policies = policies;
        this.recorder = recorder;
        this.timeout = props.approval().timeout();
    }

    @Override
    public ToolResult intercept(ToolCallContext ctx, ToolCallChain chain) {
        if (ctx.tool().riskLevel() != RiskLevel.HIGH) return chain.proceed(ctx);

        ctx.setDecision("HELD");
        ApprovalService.Handle handle = approvals.open(new ApprovalService.ApprovalDraft(ctx.callId(), ctx.agentId(),
                ctx.userId(), ctx.toolName(), ctx.tool().writeTool(), ctx.tool().riskLevel().name(), ctx.mode().name(),
                ctx.arguments()));
        ctx.setApprovalId(handle.approvalId());
        long heldAt = System.nanoTime();

        if (ctx.mode() == ApprovalMode.ASYNC) {
            ctx.setPending(true);
            handle.outcome().thenAcceptAsync(outcome -> runDeferred(ctx, chain, outcome, heldAt), deferred);
            Map<String, Object> status = new LinkedHashMap<>();
            status.put("status", "PENDING_APPROVAL");
            status.put("approvalId", handle.approvalId());
            status.put("expiresAt", handle.expiresAt().toString());
            status.put("poll", "/api/agent/approvals/" + handle.approvalId());
            return new ToolResult(List.of(ToolResult.textBlock("This call needs human approval. Approval id "
                    + handle.approvalId() + "; poll " + status.get("poll") + " for the result.")), false,
                    Map.of("agentgate", status));
        }

        ApprovalOutcome outcome;
        try {
            outcome = handle.outcome().get(timeout.toMillis() + 5_000, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            approvals.abandon(handle.approvalId());
            outcome = new ApprovalOutcome(handle.approvalId(), ApprovalStatus.EXPIRED, null, "system", "timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            approvals.abandon(handle.approvalId());
            throw new GuardRejection("APPROVAL_INTERRUPTED", "The call was interrupted while waiting for approval", null, "CANCELLED");
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } finally {
            ctx.addApprovalWaitNanos(System.nanoTime() - heldAt);
        }
        return afterDecision(ctx, chain, outcome);
    }

    /** The deferred command for ASYNC mode: runs the rest of the chain and records the final outcome. */
    private void runDeferred(ToolCallContext ctx, ToolCallChain chain, ApprovalOutcome outcome, long heldAt) {
        ctx.setPending(false);
        ctx.addApprovalWaitNanos(System.nanoTime() - heldAt);
        ToolResult result = null;
        RuntimeException error = null;
        try {
            result = afterDecision(ctx, chain, outcome);
        } catch (GuardRejection g) {
            error = g;
        } catch (RuntimeException e) {
            error = e;
            log.error("Deferred call {} failed", ctx.callId(), e);
        }
        recorder.record(ctx, result, error);
    }

    private ToolResult afterDecision(ToolCallContext ctx, ToolCallChain chain, ApprovalOutcome outcome) {
        ctx.setApprover(outcome.decidedBy());
        if (!outcome.approved()) {
            String note = outcome.note() == null ? "" : ": " + outcome.note();
            throw switch (outcome.status()) {
                case REJECTED -> new GuardRejection("APPROVAL_REJECTED", "Rejected by " + outcome.decidedBy() + note, null, "REJECTED");
                case CANCELLED -> new GuardRejection("APPROVAL_CANCELLED", "Approval cancelled" + note, null, "CANCELLED");
                default -> new GuardRejection("APPROVAL_EXPIRED", "No approver decided within " + timeout.toSeconds()
                        + " seconds", null, "EXPIRED");
            };
        }
        if (outcome.editedArguments() != null) {
            recheck(ctx, outcome.editedArguments());
            ctx.replaceArguments(outcome.editedArguments());
            ctx.addDryRunNote("arguments edited by approver " + outcome.decidedBy());
        }
        try {
            ToolResult result = chain.proceed(ctx);
            approvals.recordExecution(outcome.approvalId(), !result.isError(), result.allText(), result.isError());
            return result;
        } catch (RuntimeException e) {
            approvals.recordExecution(outcome.approvalId(), false, e.getMessage(), true);
            throw e;
        }
    }

    private void recheck(ToolCallContext ctx, Map<String, Object> edited) {
        List<String> errors = schemaValidator.validate(ctx.tool().inputSchema(), edited);
        if (!errors.isEmpty()) {
            approvals.recordExecution(ctx.approvalId(), false, "Edited arguments invalid: " + errors, true);
            throw GuardRejection.blocked("APPROVAL_EDIT_INVALID", "Approver's edited arguments are invalid: " + errors);
        }
        PolicyDecision decision = policies.decide(new PolicyRequest(ctx.agentId(), ctx.userId(), ctx.toolName(),
                ctx.tool().riskLevel(), edited));
        if (!decision.allowed()) {
            approvals.recordExecution(ctx.approvalId(), false, "Edited arguments denied: " + decision.reason(), true);
            throw new GuardRejection("APPROVAL_EDIT_DENIED", "Policy denies the edited arguments: " + decision.reason(),
                    "DENIED", "BLOCKED");
        }
        ctx.setPolicy(decision);
    }
}
