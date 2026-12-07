package io.agentgate.gateway.approval;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.common.Json;
import io.agentgate.gateway.common.NotFoundException;
import io.agentgate.gateway.killswitch.KillSwitchService;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Human approval for high-risk calls (FR4). A held call gets a CompletableFuture that completes
 * when the request is approved, rejected, times out or is cancelled by a kill switch. Futures are
 * completed only after the decision has committed (@TransactionalEventListener), so the agent
 * never sees an outcome that was rolled back.
 */
@Service
public class ApprovalService {

    private static final Logger log = LoggerFactory.getLogger(ApprovalService.class);

    /** Input for opening an approval. */
    public record ApprovalDraft(String callId, String agentId, String userId, String toolName, boolean writeTool,
                                String riskLevel, String mode, Map<String, Object> arguments) {
    }

    public record Handle(String approvalId, Instant expiresAt, CompletableFuture<ApprovalOutcome> outcome) {
    }

    /** Published after an approval request is stored; the notifier sends the webhook. */
    public record ApprovalRequestedEvent(String approvalId, String agentId, String userId, String toolName,
                                         Map<String, Object> arguments, Instant expiresAt) {
    }

    /** Published inside the deciding transaction; handled after commit. */
    public record ApprovalDecidedEvent(ApprovalOutcome outcome) {
    }

    private final ApprovalRepository repository;
    private final ApplicationEventPublisher events;
    private final Json json;
    private final Clock clock;
    private final Duration timeout;
    private final TransactionTemplate tx;
    private final Map<String, CompletableFuture<ApprovalOutcome>> waiting = new ConcurrentHashMap<>();

    public ApprovalService(ApprovalRepository repository, ApplicationEventPublisher events, Json json, Clock clock,
                           AgentGateProperties props, PlatformTransactionManager txManager, MeterRegistry meters) {
        this.repository = repository;
        this.events = events;
        this.json = json;
        this.clock = clock;
        this.timeout = props.approval().timeout();
        this.tx = new TransactionTemplate(txManager);
        Gauge.builder("agentgate.approvals.waiting", waiting, Map::size).register(meters);
    }

    @Transactional
    public Handle open(ApprovalDraft draft) {
        Instant now = clock.instant();
        String id = UUID.randomUUID().toString();
        Instant expiresAt = now.plus(timeout);
        repository.save(new ApprovalRequest(id, draft.callId(), draft.agentId(), draft.userId(), draft.toolName(),
                draft.writeTool(), draft.riskLevel(), draft.mode(), json.write(draft.arguments()), now, expiresAt));
        CompletableFuture<ApprovalOutcome> future = new CompletableFuture<>();
        waiting.put(id, future);
        events.publishEvent(new ApprovalRequestedEvent(id, draft.agentId(), draft.userId(), draft.toolName(),
                draft.arguments(), expiresAt));
        return new Handle(id, expiresAt, future);
    }

    @Transactional
    @PreAuthorize("hasAnyRole('APPROVER','ADMIN')")
    public ApprovalRequest approve(String id, Map<String, Object> editedArguments, String by, String note) {
        ApprovalRequest request = get(id);
        request.moveTo(ApprovalStatus.APPROVED, by, note, clock.instant());
        if (editedArguments != null) request.setEditedArgumentsJson(json.write(editedArguments));
        events.publishEvent(new ApprovalDecidedEvent(
                new ApprovalOutcome(id, ApprovalStatus.APPROVED, editedArguments, by, note)));
        return request;
    }

    @Transactional
    @PreAuthorize("hasAnyRole('APPROVER','ADMIN')")
    public ApprovalRequest reject(String id, String by, String note) {
        ApprovalRequest request = get(id);
        request.moveTo(ApprovalStatus.REJECTED, by, note, clock.instant());
        events.publishEvent(new ApprovalDecidedEvent(new ApprovalOutcome(id, ApprovalStatus.REJECTED, null, by, note)));
        return request;
    }

    /** Completes the waiting call once the decision is safely committed. */
    @TransactionalEventListener
    public void onDecided(ApprovalDecidedEvent event) {
        complete(event.outcome());
    }

    /** Unanswered requests are rejected after the configured timeout (default 120 s). */
    @Scheduled(fixedDelay = 1000)
    public void expireOverdue() {
        List<ApprovalRequest> overdue;
        try {
            overdue = repository.findByStatusAndExpiresAtBefore(ApprovalStatus.PENDING, clock.instant());
        } catch (RuntimeException e) {
            log.debug("Could not check for expired approvals: {}", e.getMessage());
            return;
        }
        for (ApprovalRequest r : overdue) {
            endPending(r.getId(), ApprovalStatus.EXPIRED, "system", "No decision within " + timeout.toSeconds() + " s");
        }
    }

    /** Observer: a kill switch cancels pending approvals for the agent or tools it disables (FR8). */
    @TransactionalEventListener
    public void onKillSwitch(KillSwitchService.KillSwitchActivatedEvent event) {
        for (ApprovalRequest r : repository.findByStatus(ApprovalStatus.PENDING)) {
            if (event.affects(r.getAgentId(), r.getToolName(), r.isWriteTool())) {
                endPending(r.getId(), ApprovalStatus.CANCELLED, "kill-switch", "Cancelled by kill switch #" + event.id());
            }
        }
    }

    /** A restart drops the open connections of waiting agents, so their requests cannot be honoured. */
    @EventListener(ApplicationReadyEvent.class)
    public void expireOrphansAtStartup() {
        try {
            for (ApprovalRequest r : repository.findByStatus(ApprovalStatus.PENDING)) {
                endPending(r.getId(), ApprovalStatus.EXPIRED, "system", "Gateway restarted before a decision");
            }
        } catch (RuntimeException e) {
            log.warn("Could not expire orphaned approvals at startup: {}", e.getMessage());
        }
    }

    /** Records what happened when an approved call was forwarded (used by async mode and the audit). */
    public void recordExecution(String id, boolean success, String resultText, boolean resultIsError) {
        try {
            tx.executeWithoutResult(status -> repository.findById(id).ifPresent(r -> {
                if (r.getStatus().canMoveTo(success ? ApprovalStatus.EXECUTED : ApprovalStatus.FAILED)) {
                    r.moveTo(success ? ApprovalStatus.EXECUTED : ApprovalStatus.FAILED, "system", null, clock.instant());
                }
                r.recordResult(resultText, resultIsError);
            }));
        } catch (RuntimeException e) {
            log.warn("Could not record execution of approval {}: {}", id, e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public ApprovalRequest get(String id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("No approval " + id));
    }

    @Transactional(readOnly = true)
    public Page<ApprovalRequest> list(ApprovalStatus status, Pageable pageable) {
        return status == null ? repository.findAll(pageable) : repository.findByStatus(status, pageable);
    }

    public Map<String, Object> readArguments(ApprovalRequest r) {
        return json.readMap(r.getArgumentsJson());
    }

    /** Stops waiting for a decision without changing the stored request (used when the caller gives up). */
    public void abandon(String id) {
        waiting.remove(id);
    }

    private void endPending(String id, ApprovalStatus status, String by, String note) {
        try {
            boolean changed = Boolean.TRUE.equals(tx.execute(s -> {
                ApprovalRequest r = repository.findById(id).orElse(null);
                if (r == null || r.getStatus() != ApprovalStatus.PENDING) return false;
                r.moveTo(status, by, note, clock.instant());
                return true;
            }));
            if (changed) complete(new ApprovalOutcome(id, status, null, by, note));
        } catch (RuntimeException e) {
            log.warn("Could not move approval {} to {}: {}", id, status, e.getMessage());
        }
    }

    private void complete(ApprovalOutcome outcome) {
        CompletableFuture<ApprovalOutcome> future = waiting.remove(outcome.approvalId());
        if (future != null) future.complete(outcome);
    }
}
