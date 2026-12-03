package com.earhickenbick.saas.api.service;

import com.earhickenbick.saas.api.config.SaasProperties;
import com.earhickenbick.saas.api.dto.AuthDtos.AuthResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.AcceptInvitationRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.CreateInvitationRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.InvitationCreatedResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.InvitationSummaryResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.MemberResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.UpdateMemberRoleRequest;
import com.earhickenbick.saas.core.context.TenantContext;
import com.earhickenbick.saas.core.exception.SaasExceptions.DuplicateResourceException;
import com.earhickenbick.saas.core.exception.SaasExceptions.ForbiddenOperationException;
import com.earhickenbick.saas.core.exception.SaasExceptions.InvalidTokenException;
import com.earhickenbick.saas.core.exception.SaasExceptions.OptimisticConflictException;
import com.earhickenbick.saas.core.exception.SaasExceptions.QuotaExceededException;
import com.earhickenbick.saas.core.exception.SaasExceptions.ResourceNotFoundException;
import com.earhickenbick.saas.core.security.JwtTokenService;
import com.earhickenbick.saas.core.security.PasswordPolicy;
import com.earhickenbick.saas.core.security.TenantPermission;
import com.earhickenbick.saas.core.security.TenantPrincipal;
import com.earhickenbick.saas.core.security.TenantRole;
import com.earhickenbick.saas.persistence.entity.InvitationEntity;
import com.earhickenbick.saas.persistence.entity.InvitationStatus;
import com.earhickenbick.saas.persistence.entity.TenantEntity;
import com.earhickenbick.saas.persistence.entity.UserEntity;
import com.earhickenbick.saas.persistence.repository.InvitationRepository;
import com.earhickenbick.saas.persistence.repository.TenantRepository;
import com.earhickenbick.saas.persistence.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MembershipService {

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final InvitationRepository invitationRepository;
    private final PasswordPolicy passwordPolicy;
    private final JwtTokenService jwtTokenService;
    private final AuditService auditService;
    private final SaasProperties properties;
    private final Clock clock;

    public MembershipService(
            TenantRepository tenantRepository,
            UserRepository userRepository,
            InvitationRepository invitationRepository,
            PasswordPolicy passwordPolicy,
            JwtTokenService jwtTokenService,
            AuditService auditService,
            SaasProperties properties,
            Clock clock
    ) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.invitationRepository = invitationRepository;
        this.passwordPolicy = passwordPolicy;
        this.jwtTokenService = jwtTokenService;
        this.auditService = auditService;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public InvitationCreatedResponse inviteMember(CreateInvitationRequest request) {
        TenantPrincipal principal = TenantContext.requirePrincipal();
        if (!principal.hasPermission(TenantPermission.MEMBER_INVITE)) {
            throw new ForbiddenOperationException("Role " + principal.role() + " cannot invite members");
        }
        if (!principal.role().canAssign(request.role())) {
            throw new ForbiddenOperationException("Role " + principal.role() + " cannot invite user with role " + request.role());
        }

        TenantEntity tenant = tenantRepository.findByIdForUpdate(principal.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Tenant not found"));

        long activeMembers = userRepository.countByTenantIdAndActiveTrue(principal.tenantId());
        long pendingInvites = invitationRepository.countByTenantIdAndStatus(principal.tenantId(), InvitationStatus.PENDING);
        int maxMembers = tenant.getPlanTier().maxMembers();
        if (activeMembers + pendingInvites >= maxMembers) {
            throw new QuotaExceededException(
                    "Member quota reached for plan " + tenant.getPlanTier() + " (" + (activeMembers + pendingInvites) + "/" + maxMembers + ")");
        }

        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByTenantIdAndEmail(principal.tenantId(), normalizedEmail)) {
            throw new DuplicateResourceException("User already belongs to this tenant: " + normalizedEmail);
        }
        if (invitationRepository.existsByTenantIdAndEmailAndStatus(principal.tenantId(), normalizedEmail, InvitationStatus.PENDING)) {
            throw new DuplicateResourceException("Pending invitation already exists for: " + normalizedEmail);
        }

        String rawToken = PasswordPolicy.generateOpaqueToken();
        String tokenHash = PasswordPolicy.sha256Hex(rawToken);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(Duration.ofHours(properties.getInvitation().getTtlHours()));

        InvitationEntity invitation = new InvitationEntity(
                UUID.randomUUID(),
                principal.tenantId(),
                normalizedEmail,
                request.role(),
                tokenHash,
                principal.userId(),
                expiresAt,
                now
        );
        invitationRepository.saveAndFlush(invitation);

        auditService.record(
                principal.tenantId(),
                principal.userId(),
                principal.email(),
                "MEMBER_INVITED",
                "INVITATION",
                invitation.getId().toString(),
                Map.of("invitedEmail", normalizedEmail, "role", request.role().name())
        );

        return new InvitationCreatedResponse(
                invitation.getId(),
                invitation.getTenantId(),
                invitation.getEmail(),
                invitation.getRole(),
                invitation.getStatus(),
                invitation.getExpiresAt(),
                rawToken
        );
    }

    @Transactional
    public AuthResponse acceptInvitation(AcceptInvitationRequest request) {
        String tokenHash = PasswordPolicy.sha256Hex(request.invitationToken().trim());
        InvitationEntity invitation = invitationRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidTokenException("Invalid or unknown invitation token"));

        if (invitation.getStatus() != InvitationStatus.PENDING) {
            throw new OptimisticConflictException("Invitation is no longer pending: " + invitation.getStatus());
        }

        Instant now = clock.instant();
        if (now.isAfter(invitation.getExpiresAt())) {
            invitation.markExpired();
            invitationRepository.saveAndFlush(invitation);
            throw new InvalidTokenException("Invitation has expired");
        }

        TenantEntity tenant = tenantRepository.findById(invitation.getTenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Tenant not found"));

        if (userRepository.existsByTenantIdAndEmail(tenant.getId(), invitation.getEmail())) {
            throw new DuplicateResourceException("User already exists in tenant");
        }

        String passwordHash = passwordPolicy.hashPassword(request.password());
        UserEntity newUser = new UserEntity(
                UUID.randomUUID(),
                tenant.getId(),
                invitation.getEmail(),
                passwordHash,
                invitation.getRole(),
                now
        );
        userRepository.saveAndFlush(newUser);
        invitation.markAccepted();
        invitationRepository.saveAndFlush(invitation);

        auditService.record(
                tenant.getId(),
                newUser.getId(),
                newUser.getEmail(),
                "INVITATION_ACCEPTED",
                "USER",
                newUser.getId().toString(),
                Map.of("role", newUser.getRole().name(), "invitationId", invitation.getId().toString())
        );

        TenantPrincipal principal = new TenantPrincipal(newUser.getId(), tenant.getId(), tenant.getSlug(), newUser.getEmail(), newUser.getRole());
        String jwt = jwtTokenService.issueToken(principal);
        return new AuthResponse(jwt, "Bearer", newUser.getId(), tenant.getId(), tenant.getSlug(), newUser.getEmail(), newUser.getRole(), tenant.getPlanTier());
    }

    @Transactional(readOnly = true)
    public List<MemberResponse> listMembers() {
        TenantPrincipal principal = TenantContext.requirePrincipal();
        if (!principal.hasPermission(TenantPermission.MEMBER_READ)) {
            throw new ForbiddenOperationException("Role " + principal.role() + " cannot read members");
        }
        return userRepository.findByTenantIdOrderByCreatedAtAscIdAsc(principal.tenantId())
                .stream()
                .map(MembershipService::toMemberResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<InvitationSummaryResponse> listInvitations() {
        TenantPrincipal principal = TenantContext.requirePrincipal();
        if (!principal.hasPermission(TenantPermission.MEMBER_INVITE)) {
            throw new ForbiddenOperationException("Role " + principal.role() + " cannot list invitations");
        }
        return invitationRepository.findByTenantIdOrderByCreatedAtDescIdDesc(principal.tenantId())
                .stream()
                .map(MembershipService::toInvitationSummary)
                .toList();
    }

    @Transactional
    public MemberResponse updateMemberRole(UUID targetUserId, UpdateMemberRoleRequest request) {
        TenantPrincipal principal = TenantContext.requirePrincipal();
        if (!principal.hasPermission(TenantPermission.MEMBER_MANAGE)) {
            throw new ForbiddenOperationException("Role " + principal.role() + " cannot change member roles");
        }
        if (!principal.role().canAssign(request.role())) {
            throw new ForbiddenOperationException("Role " + principal.role() + " cannot assign role " + request.role());
        }

        UserEntity target = userRepository.findByIdAndTenantId(targetUserId, principal.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Member not found: " + targetUserId));

        TenantRole previousRole = target.getRole();
        if (previousRole == TenantRole.OWNER && request.role() != TenantRole.OWNER) {
            long ownerCount = userRepository.countByTenantIdAndRoleAndActiveTrue(principal.tenantId(), TenantRole.OWNER);
            if (ownerCount <= 1) {
                throw new OptimisticConflictException("Cannot demote the last active OWNER of the tenant");
            }
        }

        target.changeRole(request.role());
        UserEntity saved = userRepository.saveAndFlush(target);

        auditService.record(
                principal.tenantId(),
                principal.userId(),
                principal.email(),
                "MEMBER_ROLE_CHANGED",
                "USER",
                saved.getId().toString(),
                Map.of("targetEmail", saved.getEmail(), "previousRole", previousRole.name(), "newRole", saved.getRole().name())
        );
        return toMemberResponse(saved);
    }

    @Transactional
    public MemberResponse anonymizeMember(UUID targetUserId) {
        TenantPrincipal principal = TenantContext.requirePrincipal();
        if (!principal.hasPermission(TenantPermission.MEMBER_MANAGE)) {
            throw new ForbiddenOperationException("Only OWNER can anonymize members (LGPD)");
        }

        UserEntity target = userRepository.findByIdAndTenantId(targetUserId, principal.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Member not found: " + targetUserId));

        if (target.getRole() == TenantRole.OWNER && target.isActive()) {
            long ownerCount = userRepository.countByTenantIdAndRoleAndActiveTrue(principal.tenantId(), TenantRole.OWNER);
            if (ownerCount <= 1) {
                throw new OptimisticConflictException("Cannot anonymize the last active OWNER of the tenant");
            }
        }

        String redactedEmail = "anon-" + target.getId() + "@redacted.local";
        String unusableHash = passwordPolicy.hashPassword(PasswordPolicy.generateOpaqueToken());
        target.anonymize(redactedEmail, unusableHash);
        UserEntity saved = userRepository.saveAndFlush(target);

        auditService.record(
                principal.tenantId(),
                principal.userId(),
                principal.email(),
                "MEMBER_ANONYMIZED",
                "USER",
                saved.getId().toString(),
                Map.of("scope", "LGPD_MEMBER_ERASURE", "redactedEmail", redactedEmail)
        );
        return toMemberResponse(saved);
    }

    public static MemberResponse toMemberResponse(UserEntity u) {
        return new MemberResponse(u.getId(), u.getTenantId(), u.getEmail(), u.getRole(), u.isActive(), u.getCreatedAt(), u.getVersion());
    }

    public static InvitationSummaryResponse toInvitationSummary(InvitationEntity i) {
        return new InvitationSummaryResponse(i.getId(), i.getEmail(), i.getRole(), i.getStatus(), i.getExpiresAt(), i.getCreatedAt());
    }
}
