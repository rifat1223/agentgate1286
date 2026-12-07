package io.agentgate.gateway.policy;

import org.springframework.security.authorization.AuthorizationDecision;

/** A Spring Security authorization decision that also carries which rule decided and why. */
public class PolicyAuthorizationDecision extends AuthorizationDecision {

    private final PolicyDecision decision;

    public PolicyAuthorizationDecision(PolicyDecision decision) {
        super(decision.allowed());
        this.decision = decision;
    }

    public PolicyDecision decision() {
        return decision;
    }

    @Override
    public String toString() {
        return "PolicyAuthorizationDecision[granted=" + isGranted() + ", rule=" + decision.ruleId() + "]";
    }
}
