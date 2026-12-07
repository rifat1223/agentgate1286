package io.agentgate.gateway.identity;

import io.agentgate.gateway.common.Clearance;

/** Immutable, cached view of an agent used on the hot path of every tool call. */
public record AgentProfile(String id, String displayName, Clearance clearance, boolean enabled, String team,
                           Integer ratePerSecond, Long dailyQuota, Integer writeCapPerHour) {

    static AgentProfile of(Agent a) {
        return new AgentProfile(a.getClientId(), a.getDisplayName(), a.getClearance(), a.isEnabled(), a.getTeam(),
                a.getRatePerSecond(), a.getDailyQuota(), a.getWriteCapPerHour());
    }
}
