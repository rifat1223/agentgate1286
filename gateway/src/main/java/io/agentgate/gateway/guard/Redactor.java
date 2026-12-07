package io.agentgate.gateway.guard;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.common.Clearance;

/**
 * Masks sensitive values (FR5). Each rule (from configuration) is a regex plus the minimum
 * clearance allowed to see the raw value; rules apply in the configured order, so phone numbers
 * are masked before the national-ID rule could mistake a 13-digit phone number for an NID.
 * Strategy: the rules are data, and a new kind of personal data is a new configuration entry.
 */
@Component
public class Redactor {

    private record CompiledRule(String name, Pattern pattern, Clearance minClearance) {
    }

    private final List<CompiledRule> rules;

    public Redactor(AgentGateProperties props) {
        List<CompiledRule> compiled = new ArrayList<>();
        for (AgentGateProperties.RedactionRule r : props.guards().redaction()) {
            compiled.add(new CompiledRule(r.name(), Pattern.compile(r.pattern()), r.minClearance()));
        }
        this.rules = List.copyOf(compiled);
    }

    /** Masks every value the given clearance may not see. */
    public String redact(String text, Clearance clearance) {
        if (text == null || text.isEmpty()) return text;
        String out = text;
        for (CompiledRule rule : rules) {
            if (clearance.atLeast(rule.minClearance())) continue;
            Matcher m = rule.pattern().matcher(out);
            if (m.find()) {
                out = m.replaceAll(Matcher.quoteReplacement("[REDACTED:" + rule.name() + "]"));
            }
        }
        return out;
    }

    /** Deep copy of a JSON-like value with every string masked as for the lowest clearance (used for the audit log). */
    public Object redactForAudit(Object value) {
        return redactDeep(value, Clearance.LOW);
    }

    /** Deep copy of a JSON-like value (maps, lists, strings) with strings masked for the given clearance. */
    @SuppressWarnings("unchecked")
    public Object redactDeep(Object value, Clearance clearance) {
        if (value instanceof String s) return redact(s, clearance);
        if (value instanceof Map<?, ?> m) {
            Map<String, Object> copy = new LinkedHashMap<>();
            ((Map<String, Object>) m).forEach((k, v) -> copy.put(k, redactDeep(v, clearance)));
            return copy;
        }
        if (value instanceof List<?> l) {
            List<Object> copy = new ArrayList<>(l.size());
            for (Object o : l) copy.add(redactDeep(o, clearance));
            return copy;
        }
        return value;
    }

    public List<String> ruleNames() {
        return rules.stream().map(CompiledRule::name).toList();
    }
}
