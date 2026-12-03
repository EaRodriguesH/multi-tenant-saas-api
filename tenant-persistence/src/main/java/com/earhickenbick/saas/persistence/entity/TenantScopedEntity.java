package com.earhickenbick.saas.persistence.entity;

import com.earhickenbick.saas.core.context.TenantContext;
import com.earhickenbick.saas.core.exception.SaasExceptions.TenantIsolationViolationException;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.Filter;
import org.hibernate.annotations.FilterDef;
import org.hibernate.annotations.ParamDef;

@MappedSuperclass
@FilterDef(name = TenantScopedEntity.TENANT_FILTER, parameters = @ParamDef(name = "tenantId", type = UUID.class))
@Filter(name = TenantScopedEntity.TENANT_FILTER, condition = "tenant_id = :tenantId")
public abstract class TenantScopedEntity {

    public static final String TENANT_FILTER = "tenantFilter";

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    protected TenantScopedEntity() {
    }

    protected TenantScopedEntity(UUID tenantId) {
        this.tenantId = tenantId;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    protected void setTenantId(UUID tenantId) {
        this.tenantId = tenantId;
    }

    @PrePersist
    @PreUpdate
    void enforceTenantBoundary() {
        Optional<UUID> activeTenant = TenantContext.currentTenantId();
        if (activeTenant.isPresent()) {
            if (this.tenantId == null) {
                this.tenantId = activeTenant.get();
            } else if (!this.tenantId.equals(activeTenant.get())) {
                throw new TenantIsolationViolationException(
                        "Cross-tenant write blocked: entity tenant " + this.tenantId + " != active tenant " + activeTenant.get());
            }
        }
        if (this.tenantId == null) {
            throw new TenantIsolationViolationException("tenantId must be set before persisting tenant-scoped entity");
        }
    }
}
