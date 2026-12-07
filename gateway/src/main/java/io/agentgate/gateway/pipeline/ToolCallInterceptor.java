package io.agentgate.gateway.pipeline;

import io.agentgate.gateway.common.ToolResult;

/**
 * One link in the guard chain (Chain of Responsibility). A guard may stop the call by throwing
 * GuardRejection, pass it on with chain.proceed(ctx), or change the result coming back
 * (Decorator style, as redaction and truncation do). Guards are Spring beans ordered by @Order:
 * adding a guard means adding a bean, not editing the pipeline.
 */
public interface ToolCallInterceptor {

    ToolResult intercept(ToolCallContext ctx, ToolCallChain chain);

    /** The rest of the chain after this guard. */
    interface ToolCallChain {
        ToolResult proceed(ToolCallContext ctx);
    }
}
