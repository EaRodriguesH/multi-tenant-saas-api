package com.earhickenbick.saas.persistence.repository;

import com.earhickenbick.saas.persistence.entity.ProjectEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ProjectRepository extends JpaRepository<ProjectEntity, UUID>, JpaSpecificationExecutor<ProjectEntity> {
    Optional<ProjectEntity> findByIdAndTenantIdAndDeletedAtIsNull(UUID id, UUID tenantId);
    Optional<ProjectEntity> findByIdAndTenantId(UUID id, UUID tenantId);
    long countByTenantIdAndDeletedAtIsNull(UUID tenantId);
    boolean existsByTenantIdAndActiveCodeKey(UUID tenantId, String activeCodeKey);
    List<ProjectEntity> findByTenantIdOrderByCreatedAtAscIdAsc(UUID tenantId);
}
