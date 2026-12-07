package io.agentgate.gateway.policy;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.agentgate.gateway.common.BadRequestException;
import io.agentgate.gateway.policy.PolicyDocument.Condition;
import io.agentgate.gateway.policy.PolicyDocument.PolicyRule;

class PolicyDocumentTest {

    @Test
    void rejectsDuplicateIdsMissingEffectAndBadRegex() {
        PolicyDocument doc = new PolicyDocument(null, List.of(
                new PolicyRule("a", null, Effect.ALLOW, "*", "*", List.of(), 1, false),
                new PolicyRule("a", null, null, "*", "*", List.of(new Condition("x", Operator.MATCHES, "(")), 1, false)));
        assertThatThrownBy(doc::validate).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("duplicate id").hasMessageContaining("effect").hasMessageContaining("regex");
    }

    @Test
    void inNeedsAList() {
        PolicyDocument doc = new PolicyDocument(null, List.of(
                new PolicyRule("a", null, Effect.ALLOW, "*", "*", List.of(new Condition("x", Operator.IN, "email")), 1, false)));
        assertThatThrownBy(doc::validate).hasMessageContaining("needs a list");
    }
}
