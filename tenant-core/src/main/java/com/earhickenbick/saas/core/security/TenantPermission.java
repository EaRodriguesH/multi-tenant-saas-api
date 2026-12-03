package com.earhickenbick.saas.core.security;

public enum TenantPermission {
    PROJECT_READ,
    PROJECT_WRITE,
    PROJECT_DELETE,
    PROJECT_READ_DELETED,
    MEMBER_READ,
    MEMBER_INVITE,
    MEMBER_MANAGE,
    AUDIT_READ,
    PLAN_READ,
    PLAN_MANAGE,
    DATA_EXPORT
}
