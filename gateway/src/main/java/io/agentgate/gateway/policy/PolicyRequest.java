package io.agentgate.gateway.policy;

import java.util.Map;

import io.agentgate.gateway.common.RiskLevel;

/** Everything a policy decision may look at: both identities, the tool and the arguments. */
public record PolicyRequest(String agentId, String userId, String toolName, RiskLevel riskLevel,
                            Map<String, Object> arguments) {

    public PolicyRequest {
        arguments = arguments == null ? Map.of() : arguments;
    }
}
