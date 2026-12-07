package io.agentgate.gateway.policy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A parsed policy version with its rules sorted by priority (lower number first, then file order). */
public record PolicySnapshot(int version, List<PolicyDocument.PolicyRule> orderedRules) {

    public static PolicySnapshot of(int version, PolicyDocument document) {
        List<PolicyDocument.PolicyRule> rules = new ArrayList<>(document.rules());
        rules.sort(Comparator.comparingInt(PolicyDocument.PolicyRule::priority)); // stable sort keeps file order
        return new PolicySnapshot(version, List.copyOf(rules));
    }
}
