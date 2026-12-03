package com.earhickenbick.saas.core.security;

import java.util.EnumSet;
import java.util.Set;

public enum TenantRole {
    OWNER(EnumSet.allOf(TenantPermission.class)),
    ADMIN(EnumSet.of(
            TenantPermission.PROJECT_READ,
            TenantPermission.PROJECT_WRITE,
            TenantPermission.PROJECT_DELETE,
            TenantPermission.PROJECT_READ_DELETED,
            TenantPermission.MEMBER_READ,
            TenantPermission.MEMBER_INVITE,
            TenantPermission.AUDIT_READ,
            TenantPermission.PLAN_READ
    )),
    MEMBER(EnumSet.of(
            TenantPermission.PROJECT_READ,
            TenantPermission.PROJECT_WRITE,
            TenantPermission.MEMBER_READ,
            TenantPermission.PLAN_READ
    ));

    private final Set<TenantPermission> permissions;

    TenantRole(Set<TenantPermission> permissions) {
        this.permissions = Set.copyOf(permissions);
    }

    public Set<TenantPermission> permissions() {
        return permissions;
    }

    public boolean hasPermission(TenantPermission permission) {
        return permissions.contains(permission);
    }

    public boolean canAssign(TenantRole targetRole) {
        if (this == OWNER) {
            return true;
        }
        return this == ADMIN && targetRole == MEMBER;
    }
}
