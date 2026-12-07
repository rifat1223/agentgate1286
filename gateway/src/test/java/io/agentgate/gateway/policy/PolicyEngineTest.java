package io.agentgate.gateway.policy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.agentgate.gateway.common.RiskLevel;
import io.agentgate.gateway.policy.PolicyDocument.Condition;
import io.agentgate.gateway.policy.PolicyDocument.PolicyRule;

class PolicyEngineTest {

    private static final PolicyRule REFUND = new PolicyRule("refund-small", null, Effect.ALLOW, "support-bot",
            "issue_refund", List.of(new Condition("customerId", Operator.EQUALS_USER, null),
            new Condition("currency", Operator.EQ, "BDT"), new Condition("amount", Operator.LTE, 2000)), 100, false);

    private static final PolicyRule READ_OWN = new PolicyRule("read-own", null, Effect.ALLOW, "support-bot", "get_*",
            List.of(new Condition("customerId", Operator.EQUALS_USER, null)), 100, false);

    private static final PolicySnapshot SNAPSHOT = PolicySnapshot.of(3, new PolicyDocument("t", List.of(REFUND, READ_OWN)));

    private static PolicyRequest refund(String user, Object amount, String currency, String customer) {
        return new PolicyRequest("support-bot", user, "issue_refund", RiskLevel.HIGH,
                Map.of("customerId", customer, "amount", amount, "currency", currency));
    }

    @Test
    void allowsRefundWithinLimitForOwnCustomer() {
        PolicyDecision d = PolicyEngine.evaluate(SNAPSHOT, refund("C1001", 2000, "BDT", "C1001"), false);
        assertThat(d.allowed()).isTrue();
        assertThat(d.ruleId()).isEqualTo("refund-small");
        assertThat(d.policyVersion()).isEqualTo(3);
    }

    @Test
    void deniesRefundAboveLimit() {
        assertThat(PolicyEngine.evaluate(SNAPSHOT, refund("C1001", 2000.01, "BDT", "C1001"), false).allowed()).isFalse();
    }

    @Test
    void deniesRefundForAnotherCustomer() {
        PolicyDecision d = PolicyEngine.evaluate(SNAPSHOT, refund("C1001", 500, "BDT", "C2002"), false);
        assertThat(d.allowed()).isFalse();
        assertThat(d.ruleId()).isEqualTo(PolicyDecision.DEFAULT_DENY);
    }

    @Test
    void deniesWhenNoEndUserIsGiven() {
        assertThat(PolicyEngine.evaluate(SNAPSHOT, refund(null, 500, "BDT", "C1001"), false).allowed()).isFalse();
    }

    @Test
    void amountAsStringNeverSatisfiesNumericCondition() {
        assertThat(PolicyEngine.evaluate(SNAPSHOT, refund("C1001", "500", "BDT", "C1001"), false).allowed()).isFalse();
    }

    @Test
    void nonFiniteNumbersNeverMatch() {
        assertThat(PolicyEngine.evaluate(SNAPSHOT, refund("C1001", Double.NEGATIVE_INFINITY, "BDT", "C1001"), false)
                .allowed()).isFalse();
    }

    @Test
    void defaultIsDenyAndUnknownAgentIsDenied() {
        PolicyRequest r = new PolicyRequest("other-bot", "C1001", "get_order", RiskLevel.LOW, Map.of("customerId", "C1001"));
        assertThat(PolicyEngine.evaluate(SNAPSHOT, r, false).allowed()).isFalse();
        assertThat(PolicyEngine.evaluate(null, r, false).allowed()).isFalse();
    }

    @Test
    void globMatchesToolPrefix() {
        PolicyRequest r = new PolicyRequest("support-bot", "C1001", "get_customer", RiskLevel.LOW, Map.of("customerId", "C1001"));
        assertThat(PolicyEngine.evaluate(SNAPSHOT, r, false).ruleId()).isEqualTo("read-own");
        assertThat(PolicyEngine.glob("get_*", "forget_order")).isFalse();
        assertThat(PolicyEngine.glob("kb_*", "kb_search")).isTrue();
    }

    @Test
    void lowerPriorityNumberWinsAndDenyCanOverride() {
        PolicyRule deny = new PolicyRule("freeze", null, Effect.DENY, "*", "issue_refund", List.of(), 10, false);
        PolicySnapshot s = PolicySnapshot.of(4, new PolicyDocument(null, List.of(REFUND, deny)));
        PolicyDecision d = PolicyEngine.evaluate(s, refund("C1001", 100, "BDT", "C1001"), false);
        assertThat(d.allowed()).isFalse();
        assertThat(d.ruleId()).isEqualTo("freeze");
    }

    @Test
    void dryRunRuleIsReportedButDoesNotDecide() {
        PolicyRule dry = new PolicyRule("would-freeze", null, Effect.DENY, "*", "issue_refund", List.of(), 10, true);
        PolicySnapshot s = PolicySnapshot.of(5, new PolicyDocument(null, List.of(REFUND, dry)));
        PolicyDecision d = PolicyEngine.evaluate(s, refund("C1001", 100, "BDT", "C1001"), false);
        assertThat(d.allowed()).isTrue();
        assertThat(d.dryRunHits()).containsExactly("would-freeze:DENY");
    }

    @Test
    void traceExplainsEveryRule() {
        PolicyDecision d = PolicyEngine.evaluate(SNAPSHOT, refund("C1001", 5000, "BDT", "C1001"), true);
        assertThat(d.trace()).hasSize(2);
        assertThat(d.trace().get(0).detail()).contains("amount").contains("LTE");
    }

    @Test
    void couldAllowFiltersToolList() {
        assertThat(PolicyEngine.couldAllow(SNAPSHOT, "support-bot", "issue_refund")).isTrue();
        assertThat(PolicyEngine.couldAllow(SNAPSHOT, "support-bot", "delete_account")).isFalse();
        assertThat(PolicyEngine.couldAllow(SNAPSHOT, "ops-bot", "issue_refund")).isFalse();
    }

    @Test
    void nestedArgumentPath() {
        PolicyRule rule = new PolicyRule("nested", null, Effect.ALLOW, "*", "t",
                List.of(new Condition("order.region", Operator.IN, List.of("dhaka", "ctg"))), 1, false);
        PolicySnapshot s = PolicySnapshot.of(1, new PolicyDocument(null, List.of(rule)));
        PolicyRequest ok = new PolicyRequest("a", null, "t", RiskLevel.LOW, Map.of("order", Map.of("region", "dhaka")));
        PolicyRequest no = new PolicyRequest("a", null, "t", RiskLevel.LOW, Map.of("order", Map.of("region", "sylhet")));
        assertThat(PolicyEngine.evaluate(s, ok, false).allowed()).isTrue();
        assertThat(PolicyEngine.evaluate(s, no, false).allowed()).isFalse();
    }
}
