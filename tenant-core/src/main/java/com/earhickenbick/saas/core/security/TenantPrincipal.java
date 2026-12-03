package com.earhickenbick.saas.core.security;

import java.util.Objects;
import java.util.UUID;

public record TenantPrincipal(
        UUID userId,
        UUID tenantId,
        String tenantSlug,
        String email,
        TenantRole role
) {
    public TenantPrincipal {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(tenantSlug, "tenantSlug must not be null");
        Objects.requireNonNull(email, "email must not be null");
        Objects.requireNonNull(role, "role must not be null");
    }

    public boolean hasPermission(TenantPermission permission) {
        return role.hasPermission(permission);
    }
}
