package io.agentgate.gateway.killswitch;

/** What a kill switch disables (FR8): one agent, one tool, or every write tool. */
public enum KillSwitchScope {
    AGENT, TOOL, ALL_WRITES
}
