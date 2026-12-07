package io.agentgate.gateway.common;

/**
 * How much personal data an agent may see in tool results (FR5).
 * A redaction rule names the minimum clearance needed to see the raw value.
 */
public enum Clearance {
    LOW, MEDIUM, HIGH;

    public boolean atLeast(Clearance other) {
        return this.ordinal() >= other.ordinal();
    }
}
