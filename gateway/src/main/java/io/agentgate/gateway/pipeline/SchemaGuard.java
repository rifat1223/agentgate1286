package io.agentgate.gateway.pipeline;

import java.util.List;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.guard.SchemaValidator;

/**
 * Rejects arguments that do not fit the tool's input schema (FR5). Runs before the policy check so
 * policies only ever see well-typed arguments; this is what stops argument smuggling (extra fields,
 * wrong types, values outside the allowed pattern).
 */
@Component
@Order(300)
public class SchemaGuard implements ToolCallInterceptor {

    private final SchemaValidator validator;

    public SchemaGuard(SchemaValidator validator) {
        this.validator = validator;
    }

    @Override
    public ToolResult intercept(ToolCallContext ctx, ToolCallChain chain) {
        List<String> errors = validator.validate(ctx.tool().inputSchema(), ctx.arguments());
        if (!errors.isEmpty()) {
            List<String> shown = errors.size() > 5 ? errors.subList(0, 5) : errors;
            throw GuardRejection.blocked("SCHEMA_INVALID", "Arguments do not match the tool's schema: "
                    + String.join("; ", shown) + (errors.size() > 5 ? " (+" + (errors.size() - 5) + " more)" : ""));
        }
        return chain.proceed(ctx);
    }
}
