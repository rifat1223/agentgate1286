package io.agentgate.gateway.policy;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One immutable version of the policy document. Only its status changes after creation. */
@Entity
@Table(name = "policy_versions")
public class PolicyVersion {

    @Id
    private Integer version;

    @Enumerated(EnumType.STRING)
    private PolicyStatus status;

    @Column(columnDefinition = "text")
    private String document;

    private String comment;
    private String createdBy;
    private Instant createdAt;
    private String activatedBy;
    private Instant activatedAt;

    protected PolicyVersion() {
    }

    public PolicyVersion(int version, String document, String comment, String createdBy) {
        this.version = version;
        this.document = document;
        this.comment = comment;
        this.createdBy = createdBy;
        this.status = PolicyStatus.DRAFT;
        this.createdAt = Instant.now();
    }

    public void changeStatus(PolicyStatus status, String by) {
        this.status = status;
        if (status == PolicyStatus.ACTIVE || status == PolicyStatus.SHADOW) {
            this.activatedBy = by;
            this.activatedAt = Instant.now();
        }
    }

    public Integer getVersion() { return version; }
    public PolicyStatus getStatus() { return status; }
    public String getDocument() { return document; }
    public String getComment() { return comment; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public String getActivatedBy() { return activatedBy; }
    public Instant getActivatedAt() { return activatedAt; }
}
