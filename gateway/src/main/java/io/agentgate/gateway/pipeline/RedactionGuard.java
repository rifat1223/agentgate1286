package io.agentgate.gateway.pipeline;

import java.util.Map;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.guard.Redactor;

/** Masks personal data in the tool's result according to the calling agent's clearance (FR5). */
@Component
@Order(800)
public class RedactionGuard implements ToolCallInterceptor {

    private final Redactor redactor;

    public RedactionGuard(Redactor redactor) {
        this.redactor = redactor;
    }

    @Override
    @SuppressWarnings("unchecked")
    public ToolResult intercept(ToolCallContext ctx, ToolCallChain chain) {
        ToolResult result = chain.proceed(ctx);
        ToolResult masked = result.mapText(text -> redactor.redact(text, ctx.agent().clearance()));
        if (masked.structuredContent() != null) {
            masked = masked.withStructuredContent(
                    (Map<String, Object>) redactor.redactDeep(masked.structuredContent(), ctx.agent().clearance()));
        }
        return masked;
    }
}
