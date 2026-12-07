package io.agentgate.gateway.policy;

import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import io.agentgate.gateway.common.Json;

@Component
public class JpaPolicyStore implements PolicyStore {

    private final PolicyVersionRepository repository;
    private final Json json;

    public JpaPolicyStore(PolicyVersionRepository repository, Json json) {
        this.repository = repository;
        this.json = json;
    }

    @Override
    @Transactional(readOnly = true)
    public Loaded load() {
        Optional<PolicySnapshot> active = repository.findFirstByStatus(PolicyStatus.ACTIVE).map(this::toSnapshot);
        Optional<PolicySnapshot> shadow = repository.findFirstByStatus(PolicyStatus.SHADOW).map(this::toSnapshot);
        return new Loaded(active, shadow);
    }

    PolicySnapshot toSnapshot(PolicyVersion v) {
        return PolicySnapshot.of(v.getVersion(), json.read(v.getDocument(), PolicyDocument.class));
    }
}
