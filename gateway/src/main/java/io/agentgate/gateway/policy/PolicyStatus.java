package io.agentgate.gateway.policy;

/**
 * DRAFT: stored, can be tested in the playground. ACTIVE: enforced (only one).
 * SHADOW: evaluated next to the active version on every call; calls it would block are logged
 * as WOULD_BLOCK but not blocked (dry-run mode, FR3). ARCHIVED: replaced.
 */
public enum PolicyStatus {
    DRAFT, ACTIVE, SHADOW, ARCHIVED
}
