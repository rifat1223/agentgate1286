package io.agentgate.gateway.pipeline;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.health.ToolHealth;
import io.agentgate.gateway.identity.AgentDirectory;
import io.agentgate.gateway.identity.AgentProfile;
import io.agentgate.gateway.killswitch.KillSwitchService;
import io.agentgate.gateway.policy.PolicyCache;
import io.agentgate.gateway.registry.ToolDefinition;
import io.agentgate.gateway.registry.ToolRegistry;

/** Entry point used by the MCP endpoint: resolves the agent and tool, then runs the pipeline. */
@Service
public class ToolCallService {

    private final AgentDirectory agents;
    private final ToolRegistry registry;
    private final ToolCallPipeline pipeline;
    private final CallRecorder recorder;
    private final PolicyCache policies;
    private final KillSwitchService killSwitches;
    private final ToolHealth health;

    public ToolCallService(AgentDirectory agents, ToolRegistry registry, ToolCallPipeline pipeline, CallRecorder recorder,
                           PolicyCache policies, KillSwitchService killSwitches, ToolHealth health) {
        this.agents = agents;
        this.registry = registry;
        this.pipeline = pipeline;
        this.recorder = recorder;
        this.policies = policies;
        this.killSwitches = killSwitches;
        this.health = health;
    }

    public ToolCallPipeline.PipelineResult call(Authentication auth, String agentId, String userId, String toolName,
                                                Map<String, Object> arguments, ApprovalMode mode) {
        Optional<AgentProfile> agent = agents.find(agentId);
        if (agent.isEmpty() || !agent.get().enabled()) {
            return reject(new ToolCallContext(null, agentId, userId, toolName, null, arguments, mode, auth),
                    GuardRejection.blocked("AGENT_UNKNOWN", "Agent '" + agentId + "' is not registered or is disabled"));
        }
        Optional<ToolDefinition> tool = registry.find(toolName);
        if (tool.isEmpty() || !tool.get().enabled()) {
            // Same message whether the tool does not exist or is disabled: do not help an agent probe for tools.
            return reject(new ToolCallContext(agent.get(), agentId, userId, toolName, null, arguments, mode, auth),
                    GuardRejection.blocked("UNKNOWN_TOOL", "No tool named '" + toolName + "' is available"));
        }
        return pipeline.execute(new ToolCallContext(agent.get(), agentId, userId, toolName, tool.get(), arguments, mode, auth));
    }

    /**
     * The tools an agent sees (FR1, FR10): enabled, not switched off, circuit not open, and allowed
     * by at least one policy rule for that agent.
     */
    public Collection<ToolDefinition> visibleTools(String agentId) {
        Optional<AgentProfile> agent = agents.find(agentId);
        if (agent.isEmpty() || !agent.get().enabled()) return java.util.List.of();
        return registry.all().stream()
                .filter(ToolDefinition::enabled)
                .filter(t -> killSwitches.blockedReason(agentId, t.name(), t.writeTool()).isEmpty())
                .filter(t -> health.isAvailable(t.name()))
                .filter(t -> policies.couldAllow(agentId, t.name()))
                .sorted(java.util.Comparator.comparing(ToolDefinition::name))
                .toList();
    }

    private ToolCallPipeline.PipelineResult reject(ToolCallContext ctx, GuardRejection rejection) {
        ToolResult result = ToolCallPipeline.rejectionResult(ctx, rejection);
        CallRecorder.Recorded recorded = recorder.record(ctx, result, rejection);
        return new ToolCallPipeline.PipelineResult(result, ctx.callId(), recorded);
    }
}
