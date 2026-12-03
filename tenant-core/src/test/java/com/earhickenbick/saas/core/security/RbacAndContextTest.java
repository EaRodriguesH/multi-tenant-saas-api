package com.earhickenbick.saas.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.earhickenbick.saas.core.context.TenantContext;
import com.earhickenbick.saas.core.exception.SaasExceptions.ValidationDomainException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RbacAndContextTest {

    @Test
    void shouldEnforceRolePermissionMatrixAndPrivilegeBoundaries() {
        assertThat(TenantRole.OWNER.hasPermission(TenantPermission.DATA_EXPORT)).isTrue();
        assertThat(TenantRole.OWNER.hasPermission(TenantPermission.PLAN_MANAGE)).isTrue();
        assertThat(TenantRole.OWNER.canAssign(TenantRole.OWNER)).isTrue();
        assertThat(TenantRole.OWNER.canAssign(TenantRole.ADMIN)).isTrue();

        assertThat(TenantRole.ADMIN.hasPermission(TenantPermission.MEMBER_INVITE)).isTrue();
        assertThat(TenantRole.ADMIN.hasPermission(TenantPermission.AUDIT_READ)).isTrue();
        assertThat(TenantRole.ADMIN.hasPermission(TenantPermission.DATA_EXPORT)).isFalse();
        assertThat(TenantRole.ADMIN.hasPermission(TenantPermission.PLAN_MANAGE)).isFalse();
        assertThat(TenantRole.ADMIN.canAssign(TenantRole.MEMBER)).isTrue();
        assertThat(TenantRole.ADMIN.canAssign(TenantRole.ADMIN)).isFalse();
        assertThat(TenantRole.ADMIN.canAssign(TenantRole.OWNER)).isFalse();

        assertThat(TenantRole.MEMBER.hasPermission(TenantPermission.PROJECT_READ)).isTrue();
        assertThat(TenantRole.MEMBER.hasPermission(TenantPermission.PROJECT_WRITE)).isTrue();
        assertThat(TenantRole.MEMBER.hasPermission(TenantPermission.PROJECT_DELETE)).isFalse();
        assertThat(TenantRole.MEMBER.hasPermission(TenantPermission.AUDIT_READ)).isFalse();
        assertThat(TenantRole.MEMBER.canAssign(TenantRole.MEMBER)).isFalse();
    }

    @Test
    void shouldRestorePreviousTenantContextWhenNestedScopeCloses() {
        TenantPrincipal p1 = new TenantPrincipal(UUID.randomUUID(), UUID.randomUUID(), "t1", "a@t1.test", TenantRole.OWNER);
        TenantPrincipal p2 = new TenantPrincipal(UUID.randomUUID(), UUID.randomUUID(), "t2", "b@t2.test", TenantRole.MEMBER);

        assertThat(TenantContext.currentPrincipal()).isEmpty();
        try (TenantContext.Scope s1 = TenantContext.open(p1)) {
            assertThat(TenantContext.requireTenantId()).isEqualTo(p1.tenantId());
            try (TenantContext.Scope s2 = TenantContext.open(p2)) {
                assertThat(TenantContext.requireTenantId()).isEqualTo(p2.tenantId());
            }
            assertThat(TenantContext.requireTenantId()).isEqualTo(p1.tenantId());
        }
        assertThat(TenantContext.currentPrincipal()).isEmpty();
    }

    @Test
    void shouldEnforcePasswordLengthAndUtf8ByteLimit() {
        PasswordPolicy policy = new PasswordPolicy(4);
        String hash = policy.hashPassword("StrongPass123!");
        assertThat(policy.matches("StrongPass123!", hash)).isTrue();
        assertThat(policy.matches("WrongPass123!", hash)).isFalse();

        assertThatThrownBy(() -> policy.hashPassword("short"))
                .isInstanceOf(ValidationDomainException.class);

        String over72Bytes = "é".repeat(37); // 74 UTF-8 bytes
        assertThatThrownBy(() -> policy.hashPassword(over72Bytes))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("72");
    }
}
