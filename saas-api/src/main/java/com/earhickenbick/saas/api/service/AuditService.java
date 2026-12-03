package com.earhickenbick.saas.api.service;

import com.earhickenbick.saas.api.dto.ProjectDtos.PageResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.AuditLogResponse;
import com.earhickenbick.saas.core.context.TenantContext;
import com.earhickenbick.saas.core.exception.SaasExceptions.ForbiddenOperationException;
import com.earhickenbick.saas.core.exception.SaasExceptions.ValidationDomainException;
import com.earhickenbick.saas.core.security.TenantPermission;
import com.earhickenbick.saas.core.security.TenantPrincipal;
import com.earhickenbick.saas.persistence.entity.AuditLogEntity;
import com.earhickenbick.saas.persistence.isolation.TenantSpecifications;
import com.earhickenbick.saas.persistence.repository.AuditLogRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService {

    private static final int MAX_PAGE = 10_000;
    private static final int MAX_SIZE = 100;

    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AuditService(AuditLogRepository auditLogRepository, ObjectMapper objectMapper, Clock clock) {
        this.auditLogRepository = auditLogRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public void record(
            UUID tenantId,
            UUID actorUserId,
            String actorEmail,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> details
    ) {
        String json = serializeDetails(details);
        AuditLogEntity entity = new AuditLogEntity(
                UUID.randomUUID(),
                tenantId,
                actorUserId,
                actorEmail,
                action,
                resourceType,
                resourceId,
                json,
                clock.instant()
        );
        auditLogRepository.saveAndFlush(entity);
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> listAuditLogs(int page, int size, String actionFilter) {
        TenantPrincipal principal = TenantContext.requirePrincipal();
        if (!principal.hasPermission(TenantPermission.AUDIT_READ)) {
            throw new ForbiddenOperationException("Role " + principal.role() + " cannot read audit logs");
        }
        validatePagination(page, size);

        Pageable pageable = PageRequest.of(page, size, Sort.by(
                Sort.Order.desc("occurredAt"),
                Sort.Order.desc("id")
        ));
        Page<AuditLogEntity> result = auditLogRepository.findAll(
                TenantSpecifications.auditLogsForTenant(principal.tenantId(), actionFilter),
                pageable
        );
        List<AuditLogResponse> items = result.getContent().stream().map(AuditService::toResponse).toList();
        return new PageResponse<>(items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    public static AuditLogResponse toResponse(AuditLogEntity e) {
        return new AuditLogResponse(
                e.getId(),
                e.getTenantId(),
                e.getActorUserId(),
                e.getActorEmail(),
                e.getAction(),
                e.getResourceType(),
                e.getResourceId(),
                e.getDetailsJson(),
                e.getOccurredAt()
        );
    }

    private String serializeDetails(Map<String, Object> details) {
        try {
            String raw = objectMapper.writeValueAsString(details == null ? Map.of() : details);
            return raw.length() <= 2000 ? raw : raw.substring(0, 1997) + "...";
        } catch (JsonProcessingException ex) {
            return "{}";
        }
    }

    static void validatePagination(int page, int size) {
        if (page < 0 || page > MAX_PAGE) {
            throw new ValidationDomainException("page must be between 0 and " + MAX_PAGE);
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new ValidationDomainException("size must be between 1 and " + MAX_SIZE);
        }
    }
}
