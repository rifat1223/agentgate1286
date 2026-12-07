package io.agentgate.gateway.policy;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.agentgate.gateway.common.BadRequestException;
import io.agentgate.gateway.common.Json;
import io.agentgate.gateway.common.NotFoundException;

/** Versioned policy management (FR3) and the policy playground (FR9). */
@Service
public class PolicyService {

    private final PolicyVersionRepository repository;
    private final JpaPolicyStore store;
    private final PolicyCache cache;
    private final Json json;
    private final ApplicationEventPublisher events;

    public PolicyService(PolicyVersionRepository repository, JpaPolicyStore store, PolicyCache cache, Json json,
                         ApplicationEventPublisher events) {
        this.repository = repository;
        this.store = store;
        this.cache = cache;
        this.json = json;
        this.events = events;
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public PolicyVersion createDraft(PolicyDocument document, String comment, String createdBy) {
        return createDraftInternal(document, comment, createdBy);
    }

    /** Also used by the demo seeder, which runs without a logged-in user. */
    @Transactional
    public PolicyVersion createDraftInternal(PolicyDocument document, String comment, String createdBy) {
        document.validate();
        int next = repository.maxVersion() + 1;
        return repository.save(new PolicyVersion(next, json.write(document), comment, createdBy));
    }

    /** Makes a version the enforced one. The previous active version is archived. */
    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public PolicyVersion activate(int version, String by) {
        return activateInternal(version, by);
    }

    @Transactional
    public PolicyVersion activateInternal(int version, String by) {
        PolicyVersion target = get(version);
        if (target.getStatus() == PolicyStatus.ACTIVE) return target;
        repository.findByStatus(PolicyStatus.ACTIVE).forEach(v -> v.changeStatus(PolicyStatus.ARCHIVED, by));
        repository.flush(); // the old ACTIVE row must be archived first: a unique index allows only one
        target.changeStatus(PolicyStatus.ACTIVE, by);
        events.publishEvent(new PolicyCache.PolicyActivatedEvent(version, PolicyStatus.ACTIVE));
        return target;
    }

    /** Runs a version in dry-run (shadow) mode next to the active one. */
    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public PolicyVersion shadow(int version, String by) {
        PolicyVersion target = get(version);
        if (target.getStatus() == PolicyStatus.ACTIVE) throw new BadRequestException("Version " + version + " is already active");
        repository.findByStatus(PolicyStatus.SHADOW).forEach(v -> v.changeStatus(PolicyStatus.DRAFT, by));
        repository.flush();
        target.changeStatus(PolicyStatus.SHADOW, by);
        events.publishEvent(new PolicyCache.PolicyActivatedEvent(version, PolicyStatus.SHADOW));
        return target;
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public void stopShadow(String by) {
        repository.findByStatus(PolicyStatus.SHADOW).forEach(v -> v.changeStatus(PolicyStatus.DRAFT, by));
        events.publishEvent(new PolicyCache.PolicyActivatedEvent(0, PolicyStatus.DRAFT));
    }

    @Transactional(readOnly = true)
    public Page<PolicyVersion> list(Pageable pageable) {
        return repository.findAll(pageable);
    }

    @Transactional(readOnly = true)
    public PolicyVersion get(int version) {
        return repository.findById(version).orElseThrow(() -> new NotFoundException("No policy version " + version));
    }

    @Transactional(readOnly = true)
    public PolicyDocument document(int version) {
        return json.read(get(version).getDocument(), PolicyDocument.class);
    }

    @Transactional(readOnly = true)
    public long count() {
        return repository.count();
    }

    /**
     * Playground (FR9): evaluates a sample call against the active version, a stored version, or an
     * unsaved draft document, and returns the decision with the full rule trace.
     */
    @Transactional(readOnly = true)
    public PolicyDecision playground(PolicyRequest request, Integer version, PolicyDocument draft) {
        PolicySnapshot snapshot;
        if (draft != null) {
            draft.validate();
            snapshot = PolicySnapshot.of(0, draft);
        } else if (version != null) {
            snapshot = store.toSnapshot(get(version));
        } else {
            snapshot = store.load().active().orElse(null);
        }
        return PolicyEngine.evaluate(snapshot, request, true);
    }

    public PolicyCache cache() {
        return cache;
    }
}
