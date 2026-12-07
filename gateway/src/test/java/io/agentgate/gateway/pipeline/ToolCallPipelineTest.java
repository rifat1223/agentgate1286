package io.agentgate.gateway.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.agentgate.gateway.common.Clearance;
import io.agentgate.gateway.common.RiskLevel;
import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.identity.AgentProfile;
import io.agentgate.gateway.registry.ToolDefinition;
import io.agentgate.gateway.registry.ToolKind;

class ToolCallPipelineTest {

    private final DownstreamCall downstream = mock(DownstreamCall.class);
    private final CallRecorder recorder = mock(CallRecorder.class);
    private final List<String> visited = new ArrayList<>();

    private ToolCallInterceptor guard(String name) {
        return (ctx, chain) -> {
            visited.add(name);
            return chain.proceed(ctx);
        };
    }

    private static ToolCallContext context() {
        AgentProfile agent = new AgentProfile("support-bot", "Support", Clearance.LOW, true, null, null, null, null);
        ToolDefinition tool = new ToolDefinition("get_order", "", ToolKind.REST, RiskLevel.LOW, null, Map.of(), false,
                true, "GET", "http://x", "/o", List.of(), List.of(), null, null, null, null, null, null);
        return new ToolCallContext(agent, "support-bot", "C1001", "get_order", tool, Map.of(), ApprovalMode.WAIT, null);
    }

    @Test
    void runsGuardsInOrderThenCallsDownstream() {
        when(downstream.invoke(any())).thenReturn(ToolResult.text("ok"));
        when(recorder.record(any(), any(), isNull())).thenReturn(new CallRecorder.Recorded("SUCCESS", 5, 1));
        ToolCallPipeline pipeline = new ToolCallPipeline(List.of(guard("kill"), guard("schema"), guard("policy")),
                downstream, recorder);

        ToolCallPipeline.PipelineResult r = pipeline.execute(context());

        assertThat(visited).containsExactly("kill", "schema", "policy");
        assertThat(r.result().allText()).isEqualTo("ok");
        verify(recorder).record(any(), any(), isNull());
    }

    @Test
    void rejectionStopsTheChainAndIsAudited() {
        when(recorder.record(any(), any(), any())).thenReturn(new CallRecorder.Recorded("BLOCKED", 1, 1));
        ToolCallInterceptor deny = (ctx, chain) -> {
            throw new GuardRejection("POLICY_DENIED", "no rule allows this", "DENIED", "BLOCKED");
        };
        ToolCallPipeline pipeline = new ToolCallPipeline(List.of(guard("kill"), deny, guard("never")), downstream, recorder);

        ToolCallPipeline.PipelineResult r = pipeline.execute(context());

        assertThat(visited).containsExactly("kill");
        assertThat(r.result().isError()).isTrue();
        assertThat(r.result().allText()).contains("POLICY_DENIED");
        assertThat(r.result().structuredContent()).containsKey("agentgate");
        verify(downstream, never()).invoke(any());
        verify(recorder).record(any(), any(), any(GuardRejection.class));
    }

    @Test
    void truncatesOversizedResultsWithNotice() {
        ToolResult big = ToolResult.text("x".repeat(1000));
        ToolResult cut = SizeLimitGuard.truncate(big, 300);
        assertThat(cut.content()).hasSize(2);
        assertThat((String) cut.content().get(0).get("text")).hasSize(300);
        assertThat(cut.allText()).contains("truncated, showing 300 of 1000");
        assertThat(SizeLimitGuard.truncate(ToolResult.text("small"), 300).allText()).isEqualTo("small");
    }
}
