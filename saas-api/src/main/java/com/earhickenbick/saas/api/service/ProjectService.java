package com.earhickenbick.saas.api.service;

import com.earhickenbick.saas.api.dto.ProjectDtos.CreateProjectRequest;
import com.earhickenbick.saas.api.dto.ProjectDtos.PageResponse;
import com.earhickenbick.saas.api.dto.ProjectDtos.ProjectResponse;
import com.earhickenbick.saas.api.dto.ProjectDtos.UpdateProjectRequest;
import com.earhickenbick.saas.core.context.TenantContext;
import com.earhickenbick.saas.core.exception.SaasExceptions.DuplicateResourceException;
import com.earhickenbick.saas.core.exception.SaasExceptions.ForbiddenOperationException;
import com.earhickenbick.saas.core.exception.SaasExceptions.OptimisticConflictException;
import com.earhickenbick.saas.core.exception.SaasExceptions.QuotaExceededException;
import com.earhickenbick.saas.core.exception.SaasExceptions.ResourceNotFoundException;
import com.earhickenbick.saas.core.exception.SaasExceptions.ValidationDomainException;
import com.earhickenbick.saas.core.security.TenantPermission;
import com.earhickenbick.saas.core.security.TenantPrincipal;
import com.earhickenbick.saas.persistence.entity.ProjectEntity;
import com.earhickenbick.saas.persistence.entity.TenantEntity;
import com.earhickenbick.saas.persistence.isolation.TenantSpecifications;
import com.earhickenbick.saas.persistence.repository.ProjectRepository;
import com.earhickenbick.saas.persistence.repository.TenantRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectService {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "updatedAt", "name", "code");

    private final ProjectRepository projectRepository;
    private final TenantRepository tenantRepository;
    private final AuditService auditService;
    private final Clock clock;

    public ProjectService(
            ProjectRepository projectRepository,
            TenantRepository tenantRepository,
            AuditService auditService,
            Clock clock
    ) {
        this.projectRepository = projectRepository;
        this.tenantRepository = tenantRepository;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional
    public ProjectResponse createProject(CreateProjectRequest request) {
        TenantPrincipal principal = requirePermission(TenantPermission.PROJECT_WRITE);
        TenantEntity tenant = tenantRepository.findByIdForUpdate(principal.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Tenant not found"));

        long currentCount = projectRepository.countByTenantIdAndDeletedAtIsNull(principal.tenantId());
        int limit = tenant.getPlanTier().maxProjects();
        if (currentCount >= limit) {
            throw new QuotaExceededException(
                    "Project quota reached for plan " + tenant.getPlanTier() + " (" + currentCount + "/" + limit + ")");
        }

        String code = request.code().trim();
        if (projectRepository.existsByTenantIdAndActiveCodeKey(principal.tenantId(), code)) {
            throw new DuplicateResourceException("Active project with code already exists: " + code);
        }

        ProjectEntity entity = new ProjectEntity(
                UUID.randomUUID(),
                principal.tenantId(),
                code,
                request.name().trim(),
                request.description() == null ? null : request.description().trim(),
                principal.userId(),
                clock.instant()
        );
        ProjectEntity saved = projectRepository.saveAndFlush(entity);

        auditService.record(
                principal.tenantId(),
                principal.userId(),
                principal.email(),
                "PROJECT_CREATED",
                "PROJECT",
                saved.getId().toString(),
                Map.of("code", saved.getCode(), "name", saved.getName())
        );
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<ProjectResponse> listProjects(int page, int size, String sortBy, String direction, boolean includeDeleted, String search) {
        TenantPrincipal principal = requirePermission(TenantPermission.PROJECT_READ);
        if (includeDeleted && !principal.hasPermission(TenantPermission.PROJECT_READ_DELETED)) {
            throw new ForbiddenOperationException("Role " + principal.role() + " cannot view soft-deleted projects");
        }
        AuditService.validatePagination(page, size);

        String field = (sortBy == null || sortBy.isBlank()) ? "createdAt" : sortBy.trim();
        if (!ALLOWED_SORT_FIELDS.contains(field)) {
            throw new ValidationDomainException("Unsupported sort field: " + field + ". Allowed: " + ALLOWED_SORT_FIELDS);
        }
        Sort.Direction dir = parseDirection(direction);
        Pageable pageable = PageRequest.of(page, size, Sort.by(
                new Sort.Order(dir, field),
                new Sort.Order(dir, "id")
        ));

        Page<ProjectEntity> result = projectRepository.findAll(
                TenantSpecifications.projectsForTenant(principal.tenantId(), includeDeleted, search),
                pageable
        );
        List<ProjectResponse> items = result.getContent().stream().map(ProjectService::toResponse).toList();
        return new PageResponse<>(items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public ProjectResponse getProject(UUID projectId) {
        TenantPrincipal principal = requirePermission(TenantPermission.PROJECT_READ);
        ProjectEntity entity = projectRepository.findByIdAndTenantIdAndDeletedAtIsNull(projectId, principal.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Project not found: " + projectId));
        return toResponse(entity);
    }

    @Transactional
    public ProjectResponse updateProject(UUID projectId, UpdateProjectRequest request, Long ifMatchVersion) {
        TenantPrincipal principal = requirePermission(TenantPermission.PROJECT_WRITE);
        ProjectEntity entity = projectRepository.findByIdAndTenantIdAndDeletedAtIsNull(projectId, principal.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Project not found: " + projectId));

        Long expectedVersion = ifMatchVersion != null ? ifMatchVersion : request.expectedVersion();
        if (expectedVersion != null && entity.getVersion() != expectedVersion) {
            throw new OptimisticConflictException(
                    "Version mismatch: expected " + expectedVersion + " but current version is " + entity.getVersion());
        }

        entity.updateDetails(
                request.name().trim(),
                request.description() == null ? null : request.description().trim(),
                clock.instant()
        );
        ProjectEntity saved = projectRepository.saveAndFlush(entity);

        auditService.record(
                principal.tenantId(),
                principal.userId(),
                principal.email(),
                "PROJECT_UPDATED",
                "PROJECT",
                saved.getId().toString(),
                Map.of("name", saved.getName(), "version", saved.getVersion())
        );
        return toResponse(saved);
    }

    @Transactional
    public void softDeleteProject(UUID projectId) {
        TenantPrincipal principal = requirePermission(TenantPermission.PROJECT_DELETE);
        ProjectEntity entity = projectRepository.findByIdAndTenantIdAndDeletedAtIsNull(projectId, principal.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Project not found: " + projectId));

        entity.softDelete(clock.instant());
        projectRepository.saveAndFlush(entity);

        auditService.record(
                principal.tenantId(),
                principal.userId(),
                principal.email(),
                "PROJECT_SOFT_DELETED",
                "PROJECT",
                entity.getId().toString(),
                Map.of("code", entity.getCode())
        );
    }

    public static ProjectResponse toResponse(ProjectEntity e) {
        return new ProjectResponse(
                e.getId(),
                e.getTenantId(),
                e.getCode(),
                e.getName(),
                e.getDescription(),
                e.getDeletedAt(),
                e.getCreatedBy(),
                e.getCreatedAt(),
                e.getUpdatedAt(),
                e.getVersion()
        );
    }

    private static TenantPrincipal requirePermission(TenantPermission permission) {
        TenantPrincipal principal = TenantContext.requirePrincipal();
        if (!principal.hasPermission(permission)) {
            throw new ForbiddenOperationException("Role " + principal.role() + " lacks permission " + permission);
        }
        return principal;
    }

    private static Sort.Direction parseDirection(String direction) {
        if (direction == null || direction.isBlank() || "desc".equalsIgnoreCase(direction.trim())) {
            return Sort.Direction.DESC;
        }
        if ("asc".equalsIgnoreCase(direction.trim())) {
            return Sort.Direction.ASC;
        }
        throw new ValidationDomainException("Sort direction must be 'asc' or 'desc'");
    }
}
