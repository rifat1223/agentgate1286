package io.agentgate.gateway.pipeline;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.killswitch.KillSwitchService;

/** First guard: a disabled agent, tool or "all writes" switch stops the call before anything else (FR8). */
@Component
@Order(100)
public class KillSwitchGuard implements ToolCallInterceptor {

    private final KillSwitchService killSwitches;

    public KillSwitchGuard(KillSwitchService killSwitches) {
        this.killSwitches = killSwitches;
    }

    @Override
    public ToolResult intercept(ToolCallContext ctx, ToolCallChain chain) {
        killSwitches.blockedReason(ctx.agentId(), ctx.toolName(), ctx.tool().writeTool()).ifPresent(reason -> {
            throw GuardRejection.blocked("KILL_SWITCH", reason);
        });
        return chain.proceed(ctx);
    }
}
