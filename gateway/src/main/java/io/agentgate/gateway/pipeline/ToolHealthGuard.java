package io.agentgate.gateway.pipeline;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.health.ToolHealth;

/** Fails fast for a tool whose circuit breaker is open, before spending policy or approval effort on it (FR10). */
@Component
@Order(200)
public class ToolHealthGuard implements ToolCallInterceptor {

    private final ToolHealth health;

    public ToolHealthGuard(ToolHealth health) {
        this.health = health;
    }

    @Override
    public ToolResult intercept(ToolCallContext ctx, ToolCallChain chain) {
        if (!health.isAvailable(ctx.toolName())) {
            throw GuardRejection.blocked("TOOL_UNAVAILABLE",
                    "Tool '" + ctx.toolName() + "' is failing and temporarily disabled (circuit open); try again later");
        }
        return chain.proceed(ctx);
    }
}
