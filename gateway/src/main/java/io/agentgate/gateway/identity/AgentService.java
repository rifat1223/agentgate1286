package io.agentgate.gateway.identity;

import java.security.SecureRandom;
import java.util.Base64;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.agentgate.gateway.common.Clearance;
import io.agentgate.gateway.common.ConflictException;
import io.agentgate.gateway.common.NotFoundException;

/** Registers agents as OAuth2 clients and manages their clearance and limits (FR2, FR6). */
@Service
public class AgentService {

    /** Returned once at registration; the secret is never shown again. */
    public record Registration(String clientId, String clientSecret) {
    }

    public record AgentChanges(String displayName, Clearance clearance, String team, Integer ratePerSecond,
                               Long dailyQuota, Integer writeCapPerHour) {
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AgentRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;

    public AgentService(AgentRepository repository, PasswordEncoder passwordEncoder, ApplicationEventPublisher events) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public Registration register(String clientId, String displayName, Clearance clearance, String team) {
        return registerWithSecret(clientId, displayName, clearance, team, newSecret());
    }

    /** Used by the demo seeder (no user logged in) and by register(). */
    @Transactional
    public Registration registerWithSecret(String clientId, String displayName, Clearance clearance, String team,
                                           String secret) {
        if (repository.existsById(clientId)) {
            throw new ConflictException("Agent '" + clientId + "' already exists");
        }
        repository.save(new Agent(clientId, displayName, passwordEncoder.encode(secret), clearance, team));
        events.publishEvent(new AgentDirectory.AgentsChangedEvent(clientId));
        return new Registration(clientId, secret);
    }

    @Transactional(readOnly = true)
    public Page<Agent> list(Pageable pageable) {
        return repository.findAll(pageable);
    }

    @Transactional(readOnly = true)
    public long count() {
        return repository.count();
    }

    @Transactional(readOnly = true)
    public Agent get(String clientId) {
        return repository.findById(clientId).orElseThrow(() -> new NotFoundException("No agent '" + clientId + "'"));
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public Agent update(String clientId, AgentChanges changes) {
        Agent agent = get(clientId);
        if (changes.displayName() != null) agent.setDisplayName(changes.displayName());
        if (changes.clearance() != null) agent.setClearance(changes.clearance());
        if (changes.team() != null) agent.setTeam(changes.team());
        agent.setRatePerSecond(changes.ratePerSecond());
        agent.setDailyQuota(changes.dailyQuota());
        agent.setWriteCapPerHour(changes.writeCapPerHour());
        events.publishEvent(new AgentDirectory.AgentsChangedEvent(clientId));
        return agent;
    }

    /** Applies limit overrides without touching anything else (used by the seeder). */
    @Transactional
    public void setLimits(String clientId, Integer ratePerSecond, Long dailyQuota, Integer writeCapPerHour) {
        Agent agent = get(clientId);
        agent.setRatePerSecond(ratePerSecond);
        agent.setDailyQuota(dailyQuota);
        agent.setWriteCapPerHour(writeCapPerHour);
        events.publishEvent(new AgentDirectory.AgentsChangedEvent(clientId));
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public Registration rotateSecret(String clientId) {
        Agent agent = get(clientId);
        String secret = newSecret();
        agent.setSecretHash(passwordEncoder.encode(secret));
        return new Registration(clientId, secret);
    }

    private static String newSecret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
