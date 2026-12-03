package com.earhickenbick.saas.persistence.repository;

import com.earhickenbick.saas.persistence.entity.InvitationEntity;
import com.earhickenbick.saas.persistence.entity.InvitationStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface InvitationRepository extends JpaRepository<InvitationEntity, UUID>, JpaSpecificationExecutor<InvitationEntity> {
    Optional<InvitationEntity> findByTokenHash(String tokenHash);
    Optional<InvitationEntity> findByIdAndTenantId(UUID id, UUID tenantId);
    List<InvitationEntity> findByTenantIdOrderByCreatedAtDescIdDesc(UUID tenantId);
    long countByTenantIdAndStatus(UUID tenantId, InvitationStatus status);
    boolean existsByTenantIdAndEmailAndStatus(UUID tenantId, String email, InvitationStatus status);
}
