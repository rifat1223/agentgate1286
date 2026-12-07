package io.agentgate.gateway.killswitch;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "kill_switches")
public class KillSwitch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    private KillSwitchScope scope;

    /** Agent id or tool name; empty for ALL_WRITES. */
    private String target;
    private String reason;
    private boolean active = true;
    private String activatedBy;
    private Instant activatedAt;
    private String deactivatedBy;
    private Instant deactivatedAt;

    protected KillSwitch() {
    }

    public KillSwitch(KillSwitchScope scope, String target, String reason, String activatedBy) {
        this.scope = scope;
        this.target = target == null ? "" : target;
        this.reason = reason;
        this.activatedBy = activatedBy;
        this.activatedAt = Instant.now();
    }

    public void deactivate(String by) {
        this.active = false;
        this.deactivatedBy = by;
        this.deactivatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public KillSwitchScope getScope() { return scope; }
    public String getTarget() { return target; }
    public String getReason() { return reason; }
    public boolean isActive() { return active; }
    public String getActivatedBy() { return activatedBy; }
    public Instant getActivatedAt() { return activatedAt; }
    public String getDeactivatedBy() { return deactivatedBy; }
    public Instant getDeactivatedAt() { return deactivatedAt; }
}
