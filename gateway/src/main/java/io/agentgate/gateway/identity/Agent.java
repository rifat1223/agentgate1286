package io.agentgate.gateway.identity;

import java.time.Instant;

import io.agentgate.gateway.common.Clearance;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A registered agent: an OAuth2 client that authenticates with client credentials (FR2). */
@Entity
@Table(name = "agents")
public class Agent {

    @Id
    @Column(name = "client_id")
    private String clientId;

    private String displayName;

    @Column(name = "secret_hash")
    private String secretHash;

    @Enumerated(EnumType.STRING)
    private Clearance clearance;

    private boolean enabled = true;

    private String team;

    private Integer ratePerSecond;

    private Long dailyQuota;

    private Integer writeCapPerHour;

    private Instant createdAt;

    protected Agent() {
    }

    public Agent(String clientId, String displayName, String secretHash, Clearance clearance, String team) {
        this.clientId = clientId;
        this.displayName = displayName;
        this.secretHash = secretHash;
        this.clearance = clearance;
        this.team = team;
        this.createdAt = Instant.now();
    }

    public String getClientId() { return clientId; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getSecretHash() { return secretHash; }
    public void setSecretHash(String secretHash) { this.secretHash = secretHash; }
    public Clearance getClearance() { return clearance; }
    public void setClearance(Clearance clearance) { this.clearance = clearance; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getTeam() { return team; }
    public void setTeam(String team) { this.team = team; }
    public Integer getRatePerSecond() { return ratePerSecond; }
    public void setRatePerSecond(Integer ratePerSecond) { this.ratePerSecond = ratePerSecond; }
    public Long getDailyQuota() { return dailyQuota; }
    public void setDailyQuota(Long dailyQuota) { this.dailyQuota = dailyQuota; }
    public Integer getWriteCapPerHour() { return writeCapPerHour; }
    public void setWriteCapPerHour(Integer writeCapPerHour) { this.writeCapPerHour = writeCapPerHour; }
    public Instant getCreatedAt() { return createdAt; }
}
