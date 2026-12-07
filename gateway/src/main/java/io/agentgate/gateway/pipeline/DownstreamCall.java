package io.agentgate.gateway.pipeline;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.downstream.DownstreamException;
import io.agentgate.gateway.downstream.ToolAdapter;
import io.agentgate.gateway.health.ToolHealth;
import io.agentgate.gateway.registry.ToolKind;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;

/** End of the chain: forwards the call through the tool's circuit breaker to the right adapter (FR10). */
@Component
public class DownstreamCall {

    private final Map<ToolKind, ToolAdapter> adapters = new EnumMap<>(ToolKind.class);
    private final ToolHealth health;

    public DownstreamCall(List<ToolAdapter> adapters, ToolHealth health) {
        for (ToolAdapter a : adapters) this.adapters.put(a.kind(), a);
        this.health = health;
    }

    public ToolResult invoke(ToolCallContext ctx) {
        ToolAdapter adapter = adapters.get(ctx.tool().kind());
        if (adapter == null) throw GuardRejection.blocked("NO_ADAPTER", "No adapter for " + ctx.tool().kind() + " tools");
        long start = System.nanoTime();
        try {
            return health.execute(ctx.toolName(), () -> adapter.invoke(ctx.tool(), ctx.arguments()));
        } catch (CallNotPermittedException e) {
            throw GuardRejection.blocked("TOOL_UNAVAILABLE",
                    "Tool '" + ctx.toolName() + "' is failing and temporarily disabled (circuit open); try again later");
        } catch (DownstreamException e) {
            ctx.markDownstreamFailed();
            return ToolResult.error("Tool '" + ctx.toolName() + "' failed: " + e.getMessage(),
                    Map.of("agentgate", Map.of("status", "DOWNSTREAM_ERROR", "callId", ctx.callId())));
        } finally {
            ctx.addDownstreamNanos(System.nanoTime() - start);
        }
    }
}
