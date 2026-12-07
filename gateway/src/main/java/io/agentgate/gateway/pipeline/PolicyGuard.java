package io.agentgate.gateway.pipeline;

import org.springframework.core.annotation.Order;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.policy.PolicyAuthorizationDecision;
import io.agentgate.gateway.policy.PolicyCache;
import io.agentgate.gateway.policy.PolicyDecision;
import io.agentgate.gateway.policy.PolicyRequest;

/**
 * Asks the custom Spring Security AuthorizationManager whether this call is allowed (FR3).
 * Also evaluates the shadow (dry-run) policy version, if any, and notes what it would have done.
 */
@Component
@Order(400)
public class PolicyGuard implements ToolCallInterceptor {

    private final AuthorizationManager<PolicyRequest> authorizationManager;
    private final PolicyCache cache;

    public PolicyGuard(AuthorizationManager<PolicyRequest> toolCallAuthorizationManager, PolicyCache cache) {
        this.authorizationManager = toolCallAuthorizationManager;
        this.cache = cache;
    }

    @Override
    public ToolResult intercept(ToolCallContext ctx, ToolCallChain chain) {
        PolicyRequest request = new PolicyRequest(ctx.agentId(), ctx.userId(), ctx.toolName(), ctx.tool().riskLevel(),
                ctx.arguments());
        var result = authorizationManager.authorize(ctx::authentication, request);
        PolicyDecision decision = result instanceof PolicyAuthorizationDecision p ? p.decision()
                : new PolicyDecision(false, PolicyDecision.DEFAULT_DENY, "No policy decision", null, null, null);
        ctx.setPolicy(decision);

        cache.decideShadow(request).ifPresent(shadow -> {
            if (decision.allowed() && !shadow.allowed()) {
                ctx.addDryRunNote("WOULD_BLOCK under shadow v" + shadow.policyVersion() + " (" + shadow.ruleId() + ")");
            } else if (!decision.allowed() && shadow.allowed()) {
                ctx.addDryRunNote("WOULD_ALLOW under shadow v" + shadow.policyVersion() + " (" + shadow.ruleId() + ")");
            }
        });
        if (!decision.dryRunHits().isEmpty()) {
            ctx.addDryRunNote("dry-run rules matched: " + String.join(", ", decision.dryRunHits()));
        }

        if (!decision.allowed()) {
            String code = PolicyDecision.FAIL_CLOSED.equals(decision.ruleId()) ? "POLICY_STORE_UNAVAILABLE" : "POLICY_DENIED";
            throw new GuardRejection(code, decision.reason(), "DENIED", "BLOCKED");
        }
        ctx.setDecision("ALLOWED");
        return chain.proceed(ctx);
    }
}
