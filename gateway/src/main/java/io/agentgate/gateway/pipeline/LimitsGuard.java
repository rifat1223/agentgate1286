package io.agentgate.gateway.pipeline;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.limits.LimitService;

/**
 * Rate limits, daily quotas and the blast-radius cap (FR6). Runs after the policy check, so calls
 * that would be denied anyway do not use up an agent's quota.
 */
@Component
@Order(500)
public class LimitsGuard implements ToolCallInterceptor {

    private final LimitService limits;

    public LimitsGuard(LimitService limits) {
        this.limits = limits;
    }

    @Override
    public ToolResult intercept(ToolCallContext ctx, ToolCallChain chain) {
        LimitService.Verdict verdict = limits.check(new LimitService.LimitRequest(ctx.agentId(), ctx.toolName(),
                ctx.tool().writeTool(), ctx.agent().ratePerSecond(), ctx.agent().dailyQuota(),
                ctx.agent().writeCapPerHour(), ctx.tool().ratePerSecond(), ctx.tool().dailyQuota()));
        if (!verdict.allowed()) {
            throw new GuardRejection(verdict.code(), verdict.reason(), null, "BLOCKED");
        }
        return chain.proceed(ctx);
    }
}
