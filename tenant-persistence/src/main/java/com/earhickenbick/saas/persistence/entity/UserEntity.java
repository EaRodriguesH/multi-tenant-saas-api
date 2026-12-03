package com.earhickenbick.saas.persistence.entity;

import com.earhickenbick.saas.core.security.TenantRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users")
public class UserEntity extends TenantScopedEntity {

    @Id
    private UUID id;

    @Column(nullable = false, length = 160)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 120)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private TenantRole role;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    private long version;

    protected UserEntity() {
    }

    public UserEntity(UUID id, UUID tenantId, String email, String passwordHash, TenantRole role, Instant createdAt) {
        super(tenantId);
        this.id = id;
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
        this.active = true;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public TenantRole getRole() {
        return role;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public long getVersion() {
        return version;
    }

    public void changeRole(TenantRole newRole) {
        this.role = newRole;
    }

    public void deactivate() {
        this.active = false;
    }

    public void anonymize(String redactedEmail, String unusablePasswordHash) {
        this.email = redactedEmail;
        this.passwordHash = unusablePasswordHash;
        this.active = false;
    }
}
