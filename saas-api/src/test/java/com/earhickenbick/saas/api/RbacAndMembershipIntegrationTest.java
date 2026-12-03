package com.earhickenbick.saas.api;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.earhickenbick.saas.api.dto.AuthDtos.AuthResponse;
import com.earhickenbick.saas.api.dto.ProjectDtos.CreateProjectRequest;
import com.earhickenbick.saas.api.dto.ProjectDtos.ProjectResponse;
import com.earhickenbick.saas.api.dto.ProjectDtos.UpdateProjectRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.AcceptInvitationRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.ChangePlanRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.CreateInvitationRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.InvitationCreatedResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.UpdateMemberRoleRequest;
import com.earhickenbick.saas.core.plan.PlanTier;
import com.earhickenbick.saas.core.security.TenantRole;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

class RbacAndMembershipIntegrationTest extends AbstractSaasIntegrationTest {

    @Test
    void shouldInviteAcceptAndRejectInvitationReuseOrUnknownToken() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("inv"), "Invite Corp", "owner@inv.test", "StrongPass123!");
        InvitationCreatedResponse invite = inviteMember(owner.accessToken(), "dev@inv.test", TenantRole.MEMBER);

        AuthResponse member = acceptInvitation(invite.invitationToken(), "MemberPass123!");
        org.assertj.core.api.Assertions.assertThat(member.role()).isEqualTo(TenantRole.MEMBER);
        org.assertj.core.api.Assertions.assertThat(member.tenantId()).isEqualTo(owner.tenantId());

        AcceptInvitationRequest reuse = new AcceptInvitationRequest(invite.invitationToken(), "AnotherPass123!");
        mockMvc.perform(post("/api/v1/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reuse)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("OPTIMISTIC_CONFLICT")));

        AcceptInvitationRequest unknown = new AcceptInvitationRequest("unknown-opaque-token-1234567890", "AnotherPass123!");
        mockMvc.perform(post("/api/v1/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unknown)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode", is("INVALID_TOKEN")));
    }

    @Test
    void shouldPreventPrivilegeEscalationByAdmin() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("esc"), "Esc Corp", "owner@esc.test", "StrongPass123!");
        mockMvc.perform(put("/api/v1/tenant/plan")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChangePlanRequest(PlanTier.PRO))))
                .andExpect(status().isOk());

        AuthResponse admin = acceptInvitation(
                inviteMember(owner.accessToken(), "admin@esc.test", TenantRole.ADMIN).invitationToken(),
                "AdminPass123!"
        );
        AuthResponse member = acceptInvitation(
                inviteMember(owner.accessToken(), "member@esc.test", TenantRole.MEMBER).invitationToken(),
                "MemberPass123!"
        );

        CreateInvitationRequest inviteOwner = new CreateInvitationRequest("rogue@esc.test", TenantRole.OWNER);
        mockMvc.perform(post("/api/v1/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(inviteOwner)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode", is("FORBIDDEN")));

        UpdateMemberRoleRequest promoteToOwner = new UpdateMemberRoleRequest(TenantRole.OWNER);
        mockMvc.perform(patch("/api/v1/members/" + member.userId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(promoteToOwner)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode", is("FORBIDDEN")));

        mockMvc.perform(put("/api/v1/tenant/plan")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChangePlanRequest(PlanTier.ENTERPRISE))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/tenant/export")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin.accessToken())))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldEnforceAdminAndMemberPermissionBoundaries() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("rbac"), "Rbac Corp", "owner@rbac.test", "StrongPass123!");
        AuthResponse member = acceptInvitation(
                inviteMember(owner.accessToken(), "member@rbac.test", TenantRole.MEMBER).invitationToken(),
                "MemberPass123!"
        );
        AuthResponse admin = acceptInvitation(
                inviteMember(owner.accessToken(), "admin@rbac.test", TenantRole.ADMIN).invitationToken(),
                "AdminPass123!"
        );

        ProjectResponse project = createProject(member.accessToken(), "MEM-1", "Member Project", "Created by member");

        mockMvc.perform(get("/api/v1/projects/" + project.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code", is("MEM-1")));

        mockMvc.perform(delete("/api/v1/projects/" + project.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(member.accessToken())))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/tenant/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(member.accessToken())))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(member.accessToken())))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/tenant/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin.accessToken())))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/members")
                        .header(HttpHeaders.AUTHORIZATION, bearer(member.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)));
    }

    @Test
    void shouldPreventDemotingLastOwnerAndEnforceLiveRoleChange() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("own"), "Own Corp", "owner@own.test", "StrongPass123!");

        mockMvc.perform(patch("/api/v1/members/" + owner.userId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateMemberRoleRequest(TenantRole.ADMIN))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("OPTIMISTIC_CONFLICT")));

        AuthResponse admin = acceptInvitation(
                inviteMember(owner.accessToken(), "a@own.test", TenantRole.ADMIN).invitationToken(),
                "AdminPass123!"
        );

        mockMvc.perform(patch("/api/v1/members/" + admin.userId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateMemberRoleRequest(TenantRole.MEMBER))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role", is("MEMBER")));

        // Existing token issued as ADMIN must immediately reflect MEMBER role from DB
        mockMvc.perform(get("/api/v1/tenant/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin.accessToken())))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldEnforceFreePlanMemberQuotaIncludingPendingInvitations() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("mquota"), "MQuota Corp", "owner@mquota.test", "StrongPass123!");

        inviteMember(owner.accessToken(), "u2@mquota.test", TenantRole.MEMBER);
        inviteMember(owner.accessToken(), "u3@mquota.test", TenantRole.ADMIN);

        CreateInvitationRequest fourth = new CreateInvitationRequest("u4@mquota.test", TenantRole.MEMBER);
        mockMvc.perform(post("/api/v1/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(fourth)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode", is("QUOTA_EXCEEDED")));
    }
}
