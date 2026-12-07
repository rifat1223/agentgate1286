package io.agentgate.gateway.pipeline;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.common.ToolResult;

/**
 * Cuts oversized results and says so (FR5). Ordered outside the redaction guard, so values are
 * masked first and truncation can never leave half of a phone number visible.
 */
@Component
@Order(700)
public class SizeLimitGuard implements ToolCallInterceptor {

    private final int defaultMax;

    public SizeLimitGuard(AgentGateProperties props) {
        this.defaultMax = props.guards().maxResultChars();
    }

    @Override
    public ToolResult intercept(ToolCallContext ctx, ToolCallChain chain) {
        ToolResult result = chain.proceed(ctx);
        int max = ctx.tool().maxResultChars() != null ? ctx.tool().maxResultChars() : defaultMax;
        return truncate(result, max);
    }

    static ToolResult truncate(ToolResult result, int max) {
        int total = 0;
        for (Map<String, Object> block : result.content()) {
            if (block.get("text") instanceof String s) total += s.length();
        }
        if (total <= max) return result;

        List<Map<String, Object>> out = new ArrayList<>();
        int budget = max;
        for (Map<String, Object> block : result.content()) {
            if (!(block.get("text") instanceof String s)) {
                out.add(block);
                continue;
            }
            if (budget <= 0) break;
            String kept = s.length() <= budget ? s : s.substring(0, budget);
            budget -= kept.length();
            out.add(ToolResult.textBlock(kept));
        }
        out.add(ToolResult.textBlock("[AgentGate: result truncated, showing " + max + " of " + total
                + " characters]"));
        return new ToolResult(out, result.isError(), null);
    }
}
