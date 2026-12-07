package io.agentgate.gateway.policy;

import java.util.Optional;

/**
 * Port to wherever policies live. The cache only talks to this interface, so the QA4 outage test
 * can swap in a store that fails, and the storage could move out of PostgreSQL later.
 */
public interface PolicyStore {

    /** Loaded together so the active and shadow versions are consistent with each other. */
    record Loaded(Optional<PolicySnapshot> active, Optional<PolicySnapshot> shadow) {
    }

    /** @throws RuntimeException when the store cannot be reached */
    Loaded load();
}
