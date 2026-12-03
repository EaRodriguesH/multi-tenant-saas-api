package com.earhickenbick.saas.persistence.repository;

import com.earhickenbick.saas.persistence.entity.AuditLogEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.repository.Repository;

public interface AuditLogRepository extends Repository<AuditLogEntity, UUID> {
    AuditLogEntity save(AuditLogEntity entity);
    AuditLogEntity saveAndFlush(AuditLogEntity entity);
    Page<AuditLogEntity> findAll(Specification<AuditLogEntity> spec, Pageable pageable);
    List<AuditLogEntity> findByTenantIdOrderByOccurredAtAscIdAsc(UUID tenantId);
    long countByTenantId(UUID tenantId);
}
