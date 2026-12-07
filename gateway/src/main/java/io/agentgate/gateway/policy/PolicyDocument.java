package io.agentgate.gateway.policy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import io.agentgate.gateway.common.BadRequestException;

/**
 * A complete, versioned set of policy rules (FR3). Anything no rule allows is denied.
 *
 * <pre>
 * { "rules": [ { "id": "refund-small", "effect": "ALLOW", "agent": "support-bot", "tool": "issue_refund",
 *                "priority": 100, "conditions": [ {"arg": "amount", "op": "LTE", "value": 2000},
 *                                                 {"arg": "customerId", "op": "EQUALS_USER"} ] } ] }
 * </pre>
 */
public record PolicyDocument(String description, List<PolicyRule> rules) {

    public PolicyDocument {
        rules = rules == null ? List.of() : List.copyOf(rules);
    }

    public record PolicyRule(String id, String description, Effect effect, String agent, String tool,
                             List<Condition> conditions, Integer priority, Boolean dryRun) {

        public PolicyRule {
            conditions = conditions == null ? List.of() : List.copyOf(conditions);
            agent = agent == null || agent.isBlank() ? "*" : agent;
            tool = tool == null || tool.isBlank() ? "*" : tool;
            priority = priority == null ? 1000 : priority;
            dryRun = dryRun != null && dryRun;
        }
    }

    /** "arg" is a dotted path into the call's arguments; "value" may use ${user} or ${agent}. */
    public record Condition(String arg, Operator op, Object value) {
    }

    /** Checks the document before it is stored, so a broken policy can never be activated. */
    public void validate() {
        List<String> problems = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < rules.size(); i++) {
            PolicyRule r = rules.get(i);
            String where = "rules[" + i + "]";
            if (r.id() == null || r.id().isBlank()) problems.add(where + ": id is required");
            else if (!ids.add(r.id())) problems.add(where + ": duplicate id '" + r.id() + "'");
            if (r.effect() == null) problems.add(where + ": effect must be ALLOW or DENY");
            for (int j = 0; j < r.conditions().size(); j++) {
                Condition c = r.conditions().get(j);
                String cw = where + ".conditions[" + j + "]";
                if (c.arg() == null || c.arg().isBlank()) problems.add(cw + ": arg is required");
                if (c.op() == null) problems.add(cw + ": op is required");
                else if ((c.op() == Operator.IN || c.op() == Operator.NOT_IN) && !(c.value() instanceof List<?>)) {
                    problems.add(cw + ": " + c.op() + " needs a list value");
                } else if (c.op() == Operator.MATCHES) {
                    try {
                        Pattern.compile(String.valueOf(c.value()));
                    } catch (PatternSyntaxException e) {
                        problems.add(cw + ": invalid regex");
                    }
                } else if (c.op() != Operator.EQUALS_USER && c.op() != Operator.PRESENT && c.op() != Operator.ABSENT
                        && c.value() == null) {
                    problems.add(cw + ": value is required for " + c.op());
                }
            }
        }
        if (!problems.isEmpty()) throw new BadRequestException("Invalid policy: " + String.join("; ", problems));
    }
}
