package com.earhickenbick.saas.api;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.earhickenbick.saas.api.dto.AuthDtos.AuthResponse;
import com.earhickenbick.saas.api.dto.ProjectDtos.CreateProjectRequest;
import com.earhickenbick.saas.api.dto.ProjectDtos.ProjectResponse;
import com.earhickenbick.saas.api.dto.ProjectDtos.UpdateProjectRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.ChangePlanRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.InvitationCreatedResponse;
import com.earhickenbick.saas.core.plan.PlanTier;
import com.earhickenbick.saas.core.security.TenantRole;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

class ProjectLifecycleAndQuotaIntegrationTest extends AbstractSaasIntegrationTest {

    @Test
    void shouldCreateReadUpdateWithEtagAndRejectStaleVersion() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("crud"), "Crud Corp", "owner@crud.test", "StrongPass123!");
        ProjectResponse created = createProject(owner.accessToken(), "CORE-1", "Initial Name", "Desc 1");

        mockMvc.perform(get("/api/v1/projects/" + created.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"" + created.version() + "\""))
                .andExpect(jsonPath("$.code", is("CORE-1")));

        UpdateProjectRequest validUpdate = new UpdateProjectRequest("Updated Name", "Desc 2", null);
        mockMvc.perform(put("/api/v1/projects/" + created.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .header(HttpHeaders.IF_MATCH, "\"" + created.version() + "\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("Updated Name")))
                .andExpect(jsonPath("$.version", is((int) (created.version() + 1))));

        UpdateProjectRequest staleUpdate = new UpdateProjectRequest("Stale Name", "Desc 3", null);
        mockMvc.perform(put("/api/v1/projects/" + created.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .header(HttpHeaders.IF_MATCH, "\"" + created.version() + "\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(staleUpdate)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("OPTIMISTIC_CONFLICT")));
    }

    @Test
    void shouldRejectInvalidIfMatchHeader() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("etag"), "Etag Corp", "owner@etag.test", "StrongPass123!");
        ProjectResponse created = createProject(owner.accessToken(), "ETAG-1", "Etag Project", null);

        UpdateProjectRequest req = new UpdateProjectRequest("New Name", null, null);
        mockMvc.perform(put("/api/v1/projects/" + created.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .header(HttpHeaders.IF_MATCH, "not-a-number")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("VALIDATION_ERROR")));
    }

    @Test
    void shouldSoftDeleteAndAllowCodeReuseAndAdminIncludeDeleted() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("soft"), "Soft Corp", "owner@soft.test", "StrongPass123!");
        InvitationCreatedResponse invite = inviteMember(owner.accessToken(), "member@soft.test", TenantRole.MEMBER);
        AuthResponse member = acceptInvitation(invite.invitationToken(), "MemberPass123!");

        ProjectResponse first = createProject(owner.accessToken(), "REUSE-1", "First Version", "Old");

        mockMvc.perform(delete("/api/v1/projects/" + first.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/projects/" + first.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isNotFound());

        ProjectResponse recreated = createProject(owner.accessToken(), "REUSE-1", "Second Version", "New");
        org.assertj.core.api.Assertions.assertThat(recreated.id()).isNotEqualTo(first.id());

        mockMvc.perform(get("/api/v1/projects")
                        .param("includeDeleted", "true")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)));

        mockMvc.perform(get("/api/v1/projects")
                        .param("includeDeleted", "true")
                        .header(HttpHeaders.AUTHORIZATION, bearer(member.accessToken())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode", is("FORBIDDEN")));
    }

    @Test
    void shouldRejectDuplicateActiveCodeWithinSameTenantButAllowAcrossTenants() throws Exception {
        AuthResponse tenantA = registerTenant(uniqueSlug("code-a"), "Code A", "a@code.test", "StrongPass123!");
        AuthResponse tenantB = registerTenant(uniqueSlug("code-b"), "Code B", "b@code.test", "StrongPass123!");

        createProject(tenantA.accessToken(), "SHARED-01", "Alpha", null);
        createProject(tenantB.accessToken(), "SHARED-01", "Beta", null);

        CreateProjectRequest dup = new CreateProjectRequest("SHARED-01", "Duplicate", null);
        mockMvc.perform(post("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dup)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("DUPLICATE_RESOURCE")));
    }

    @Test
    void shouldSupportPaginationSortingSearchAndRejectInvalidSortField() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("page"), "Page Corp", "owner@page.test", "StrongPass123!");
        createProject(owner.accessToken(), "PRJ-B", "Billing Engine", "Payments");
        createProject(owner.accessToken(), "PRJ-A", "Analytics Core", "Reports");
        createProject(owner.accessToken(), "PRJ-C", "Billing Portal", "Invoices");

        mockMvc.perform(get("/api/v1/projects")
                        .param("search", "billing")
                        .param("sortBy", "code")
                        .param("direction", "asc")
                        .param("page", "0")
                        .param("size", "1")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements", is(2)))
                .andExpect(jsonPath("$.totalPages", is(2)))
                .andExpect(jsonPath("$.items[0].code", is("PRJ-B")));

        mockMvc.perform(get("/api/v1/projects")
                        .param("sortBy", "tenantId")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("VALIDATION_ERROR")));
    }

    @Test
    void shouldEnforceFreePlanProjectQuotaAndUnlockAfterProUpgrade() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("quota"), "Quota Corp", "owner@quota.test", "StrongPass123!");

        createProject(owner.accessToken(), "Q-1", "Project 1", null);
        createProject(owner.accessToken(), "Q-2", "Project 2", null);
        createProject(owner.accessToken(), "Q-3", "Project 3", null);

        CreateProjectRequest fourth = new CreateProjectRequest("Q-4", "Project 4", null);
        mockMvc.perform(post("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(fourth)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode", is("QUOTA_EXCEEDED")));

        ChangePlanRequest upgrade = new ChangePlanRequest(PlanTier.PRO);
        mockMvc.perform(put("/api/v1/tenant/plan")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(upgrade)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planTier", is("PRO")))
                .andExpect(jsonPath("$.maxProjects", is(25)))
                .andExpect(jsonPath("$.activeProjects", is(3)));

        mockMvc.perform(post("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(fourth)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", notNullValue()));
    }

    @Test
    void shouldValidateProjectCodePattern() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("val"), "Val Corp", "owner@val.test", "StrongPass123!");
        CreateProjectRequest invalidCode = new CreateProjectRequest("invalid lowercase", "Bad", null);

        mockMvc.perform(post("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidCode)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.errors.code", notNullValue()));
    }
}
