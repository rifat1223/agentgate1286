package io.agentgate.gateway.common;

import java.util.Locale;

/** Risk level of a tool (FR1). HIGH tools always need human approval (FR4). */
public enum RiskLevel {
    LOW, MEDIUM, HIGH;

    public static RiskLevel parse(String value, RiskLevel fallback) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return RiskLevel.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Unknown risk level '" + value + "' (use low, medium or high)");
        }
    }
}
