package com.earhickenbick.saas.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "audit_logs")
public class AuditLogEntity extends TenantScopedEntity {

    @Id
    private UUID id;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_email", nullable = false, updatable = false, length = 160)
    private String actorEmail;

    @Column(nullable = false, updatable = false, length = 64)
    private String action;

    @Column(name = "resource_type", nullable = false, updatable = false, length = 64)
    private String resourceType;

    @Column(name = "resource_id", nullable = false, updatable = false, length = 64)
    private String resourceId;

    @Column(name = "details_json", nullable = false, updatable = false, length = 2000)
    private String detailsJson;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected AuditLogEntity() {
    }

    public AuditLogEntity(
            UUID id,
            UUID tenantId,
            UUID actorUserId,
            String actorEmail,
            String action,
            String resourceType,
            String resourceId,
            String detailsJson,
            Instant occurredAt
    ) {
        super(tenantId);
        this.id = id;
        this.actorUserId = actorUserId;
        this.actorEmail = actorEmail;
        this.action = action;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.detailsJson = detailsJson;
        this.occurredAt = occurredAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public String getActorEmail() {
        return actorEmail;
    }

    public String getAction() {
        return action;
    }

    public String getResourceType() {
        return resourceType;
    }

    public String getResourceId() {
        return resourceId;
    }

    public String getDetailsJson() {
        return detailsJson;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    @PreUpdate
    void preventUpdate() {
        throw new UnsupportedOperationException("Audit log entries are immutable and cannot be updated");
    }

    @PreRemove
    void preventDelete() {
        throw new UnsupportedOperationException("Audit log entries are immutable and cannot be deleted");
    }
}
