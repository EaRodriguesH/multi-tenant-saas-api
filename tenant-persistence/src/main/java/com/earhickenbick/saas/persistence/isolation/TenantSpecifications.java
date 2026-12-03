package com.earhickenbick.saas.persistence.isolation;

import com.earhickenbick.saas.persistence.entity.AuditLogEntity;
import com.earhickenbick.saas.persistence.entity.ProjectEntity;
import com.earhickenbick.saas.persistence.entity.TenantScopedEntity;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

public final class TenantSpecifications {

    private TenantSpecifications() {
    }

    public static <T extends TenantScopedEntity> Specification<T> forTenant(UUID tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is mandatory for tenant-scoped queries");
        }
        return (root, query, cb) -> cb.equal(root.get("tenantId"), tenantId);
    }

    public static Specification<ProjectEntity> projectsForTenant(UUID tenantId, boolean includeDeleted, String search) {
        Specification<ProjectEntity> spec = forTenant(tenantId);
        if (!includeDeleted) {
            spec = spec.and((root, query, cb) -> cb.isNull(root.get("deletedAt")));
        }
        if (search != null && !search.isBlank()) {
            String escaped = escapeLike(search.trim().toLowerCase(Locale.ROOT));
            String pattern = "%" + escaped + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name")), pattern, '\\'),
                    cb.like(cb.lower(root.get("code")), pattern, '\\')
            ));
        }
        return spec;
    }

    public static Specification<AuditLogEntity> auditLogsForTenant(UUID tenantId, String actionFilter) {
        Specification<AuditLogEntity> spec = forTenant(tenantId);
        if (actionFilter != null && !actionFilter.isBlank()) {
            String normalized = actionFilter.trim().toUpperCase(Locale.ROOT);
            spec = spec.and((root, query, cb) -> cb.equal(root.get("action"), normalized));
        }
        return spec;
    }

    public static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}
