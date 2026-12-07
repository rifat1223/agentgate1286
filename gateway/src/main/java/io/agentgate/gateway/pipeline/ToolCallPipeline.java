package io.agentgate.gateway.pipeline;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.ToolResult;

/**
 * Runs a call through every ToolCallInterceptor bean in @Order order and finally the downstream
 * call. Whatever happens, exactly one audit record is written per pass (FR7).
 * Proxy: to the agent, the gateway looks like the tool itself.
 */
@Component
public class ToolCallPipeline {

    public record PipelineResult(ToolResult result, String callId, CallRecorder.Recorded recorded) {
    }

    private final List<ToolCallInterceptor> interceptors;
    private final DownstreamCall downstream;
    private final CallRecorder recorder;

    public ToolCallPipeline(List<ToolCallInterceptor> interceptors, DownstreamCall downstream, CallRecorder recorder) {
        this.interceptors = List.copyOf(interceptors); // Spring sorts injected lists by @Order
        this.downstream = downstream;
        this.recorder = recorder;
    }

    public PipelineResult execute(ToolCallContext ctx) {
        ToolResult result = null;
        RuntimeException error = null;
        try {
            result = chainFrom(0).proceed(ctx);
        } catch (GuardRejection rejection) {
            error = rejection;
            result = rejectionResult(ctx, rejection);
        } catch (RuntimeException unexpected) {
            error = unexpected;
            result = ToolResult.error("AgentGate could not complete the call (internal error). Call id: " + ctx.callId(),
                    Map.of("agentgate", Map.of("status", "INTERNAL_ERROR", "callId", ctx.callId())));
        }
        CallRecorder.Recorded recorded = recorder.record(ctx, result, error);
        return new PipelineResult(result, ctx.callId(), recorded);
    }

    /** The chain starting at guard `index`; past the last guard is the downstream call. */
    private ToolCallInterceptor.ToolCallChain chainFrom(int index) {
        if (index >= interceptors.size()) return downstream::invoke;
        ToolCallInterceptor current = interceptors.get(index);
        return ctx -> current.intercept(ctx, chainFrom(index + 1));
    }

    static ToolResult rejectionResult(ToolCallContext ctx, GuardRejection rejection) {
        return ToolResult.error("Blocked by AgentGate (" + rejection.code() + "): " + rejection.getMessage(),
                Map.of("agentgate", Map.of("status", rejection.code(), "reason", rejection.getMessage(),
                        "callId", ctx.callId())));
    }

    public List<String> guardNames() {
        return interceptors.stream().map(i -> i.getClass().getSimpleName()).toList();
    }
}
