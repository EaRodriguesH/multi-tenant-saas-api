package com.earhickenbick.saas.api.dto;

import com.earhickenbick.saas.core.plan.PlanTier;
import com.earhickenbick.saas.core.security.TenantRole;
import com.earhickenbick.saas.persistence.entity.InvitationStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TenantAdminDtos {

    private TenantAdminDtos() {
    }

    public record CreateInvitationRequest(
            @NotBlank @Email @Size(max = 160)
            String email,
            @NotNull
            TenantRole role
    ) {
    }

    public record InvitationCreatedResponse(
            UUID id,
            UUID tenantId,
            String email,
            TenantRole role,
            InvitationStatus status,
            Instant expiresAt,
            String invitationToken
    ) {
    }

    public record InvitationSummaryResponse(
            UUID id,
            String email,
            TenantRole role,
            InvitationStatus status,
            Instant expiresAt,
            Instant createdAt
    ) {
    }

    public record AcceptInvitationRequest(
            @NotBlank @Size(min = 16, max = 200)
            String invitationToken,
            @NotBlank @Size(min = 8, max = 72)
            String password
    ) {
    }

    public record MemberResponse(
            UUID id,
            UUID tenantId,
            String email,
            TenantRole role,
            boolean active,
            Instant createdAt,
            long version
    ) {
    }

    public record UpdateMemberRoleRequest(
            @NotNull
            TenantRole role
    ) {
    }

    public record ChangePlanRequest(
            @NotNull
            PlanTier planTier
    ) {
    }

    public record PlanUsageResponse(
            UUID tenantId,
            String tenantSlug,
            PlanTier planTier,
            long activeProjects,
            int maxProjects,
            long activeMembers,
            long pendingInvitations,
            int maxMembers,
            int requestsPerMinute
    ) {
    }

    public record AuditLogResponse(
            UUID id,
            UUID tenantId,
            UUID actorUserId,
            String actorEmail,
            String action,
            String resourceType,
            String resourceId,
            String detailsJson,
            Instant occurredAt
    ) {
    }

    public record TenantExportResponse(
            Instant exportedAt,
            UUID tenantId,
            String tenantSlug,
            String tenantName,
            PlanTier planTier,
            List<MemberResponse> members,
            List<ProjectDtos.ProjectResponse> projects,
            List<InvitationSummaryResponse> invitations,
            List<AuditLogResponse> auditLogs
    ) {
    }
}
