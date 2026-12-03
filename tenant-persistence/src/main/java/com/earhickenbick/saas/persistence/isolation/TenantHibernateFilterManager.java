package com.earhickenbick.saas.persistence.isolation;

import com.earhickenbick.saas.core.context.TenantContext;
import com.earhickenbick.saas.persistence.entity.TenantScopedEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.Session;
import org.springframework.stereotype.Component;

@Component
public class TenantHibernateFilterManager {

    @PersistenceContext
    private EntityManager entityManager;

    public void syncFilterWithContext() {
        Session session = entityManager.unwrap(Session.class);
        Optional<UUID> tenantId = TenantContext.currentTenantId();
        if (tenantId.isPresent()) {
            session.enableFilter(TenantScopedEntity.TENANT_FILTER)
                    .setParameter("tenantId", tenantId.get());
        } else {
            session.disableFilter(TenantScopedEntity.TENANT_FILTER);
        }
    }
}
