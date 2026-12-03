package com.earhickenbick.saas.api.service;

import com.earhickenbick.saas.api.dto.ProjectDtos.ProjectResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.AuditLogResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.ChangePlanRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.InvitationSummaryResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.MemberResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.PlanUsageResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.TenantExportResponse;
import com.earhickenbick.saas.core.context.TenantContext;
import com.earhickenbick.saas.core.exception.SaasExceptions.ForbiddenOperationException;
import com.earhickenbick.saas.core.exception.SaasExceptions.ResourceNotFoundException;
import com.earhickenbick.saas.core.plan.PlanTier;
import com.earhickenbick.saas.core.security.TenantPermission;
import com.earhickenbick.saas.core.security.TenantPrincipal;
import com.earhickenbick.saas.persistence.entity.InvitationStatus;
import com.earhickenbick.saas.persistence.entity.TenantEntity;
import com.earhickenbick.saas.persistence.repository.AuditLogRepository;
import com.earhickenbick.saas.persistence.repository.InvitationRepository;
import com.earhickenbick.saas.persistence.repository.ProjectRepository;
import com.earhickenbick.saas.persistence.repository.TenantRepository;
import com.earhickenbick.saas.persistence.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TenantAdminService {

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final InvitationRepository invitationRepository;
    private final AuditLogRepository auditLogRepository;
    private final AuditService auditService;
    private final Clock clock;

    public TenantAdminService(
            TenantRepository tenantRepository,
            UserRepository userRepository,
            ProjectRepository projectRepository,
            InvitationRepository invitationRepository,
            AuditLogRepository auditLogRepository,
            AuditService auditService,
            Clock clock
    ) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
        this.invitationRepository = invitationRepository;
        this.auditLogRepository = auditLogRepository;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PlanUsageResponse getPlanUsage() {
        TenantPrincipal principal = TenantContext.requirePrincipal();
        if (!principal.hasPermission(TenantPermission.PLAN_READ)) {
            throw new ForbiddenOperationException("Role " + principal.role() + " cannot view plan usage");
        }
        TenantEntity tenant = tenantRepository.findById(principal.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Tenant not found"));
        return buildPlanUsage(tenant);
    }

    @Transactional
    public PlanUsageResponse changePlan(ChangePlanRequest request) {
        TenantPrincipal principal = TenantContext.requirePrincipal();
        if (!principal.hasPermission(TenantPermission.PLAN_MANAGE)) {
            throw new ForbiddenOperationException("Only OWNER can change the tenant plan");
        }
        TenantEntity tenant = tenantRepository.findById(principal.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Tenant not found"));

        PlanTier previous = tenant.getPlanTier();
        tenant.changePlan(request.planTier(), clock.instant());
        tenantRepository.saveAndFlush(tenant);

        auditService.record(
                principal.tenantId(),
                principal.userId(),
                principal.email(),
                "TENANT_PLAN_CHANGED",
                "TENANT",
                tenant.getId().toString(),
                Map.of("previousPlan", previous.name(), "newPlan", request.planTier().name())
        );
        return buildPlanUsage(tenant);
    }

    @Transactional
    public TenantExportResponse exportTenantData() {
        TenantPrincipal principal = TenantContext.requirePrincipal();
        if (!principal.hasPermission(TenantPermission.DATA_EXPORT)) {
            throw new ForbiddenOperationException("Only OWNER can export tenant data (LGPD)");
        }
        UUID tenantId = principal.tenantId();
        TenantEntity tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant not found"));

        Instant now = clock.instant();
        auditService.record(
                tenantId,
                principal.userId(),
                principal.email(),
                "TENANT_DATA_EXPORTED",
                "TENANT",
                tenantId.toString(),
                Map.of("format", "JSON", "scope", "LGPD_FULL_TENANT")
        );

        List<MemberResponse> members = userRepository.findByTenantIdOrderByCreatedAtAscIdAsc(tenantId)
                .stream().map(MembershipService::toMemberResponse).toList();
        List<ProjectResponse> projects = projectRepository.findByTenantIdOrderByCreatedAtAscIdAsc(tenantId)
                .stream().map(ProjectService::toResponse).toList();
        List<InvitationSummaryResponse> invitations = invitationRepository.findByTenantIdOrderByCreatedAtDescIdDesc(tenantId)
                .stream().map(MembershipService::toInvitationSummary).toList();
        List<AuditLogResponse> auditLogs = auditLogRepository.findByTenantIdOrderByOccurredAtAscIdAsc(tenantId)
                .stream().map(AuditService::toResponse).toList();

        return new TenantExportResponse(
                now,
                tenant.getId(),
                tenant.getSlug(),
                tenant.getName(),
                tenant.getPlanTier(),
                members,
                projects,
                invitations,
                auditLogs
        );
    }

    private PlanUsageResponse buildPlanUsage(TenantEntity tenant) {
        UUID tenantId = tenant.getId();
        long activeProjects = projectRepository.countByTenantIdAndDeletedAtIsNull(tenantId);
        long activeMembers = userRepository.countByTenantIdAndActiveTrue(tenantId);
        long pendingInvites = invitationRepository.countByTenantIdAndStatus(tenantId, InvitationStatus.PENDING);
        PlanTier tier = tenant.getPlanTier();
        return new PlanUsageResponse(
                tenantId,
                tenant.getSlug(),
                tier,
                activeProjects,
                tier.maxProjects(),
                activeMembers,
                pendingInvites,
                tier.maxMembers(),
                tier.requestsPerMinute()
        );
    }
}
