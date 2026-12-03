package com.earhickenbick.saas.persistence.repository;

import com.earhickenbick.saas.core.security.TenantRole;
import com.earhickenbick.saas.persistence.entity.UserEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface UserRepository extends JpaRepository<UserEntity, UUID>, JpaSpecificationExecutor<UserEntity> {
    Optional<UserEntity> findByTenantIdAndEmail(UUID tenantId, String email);
    Optional<UserEntity> findByIdAndTenantId(UUID id, UUID tenantId);
    List<UserEntity> findByTenantIdOrderByCreatedAtAscIdAsc(UUID tenantId);
    long countByTenantIdAndActiveTrue(UUID tenantId);
    long countByTenantIdAndRoleAndActiveTrue(UUID tenantId, TenantRole role);
    boolean existsByTenantIdAndEmail(UUID tenantId, String email);
}
