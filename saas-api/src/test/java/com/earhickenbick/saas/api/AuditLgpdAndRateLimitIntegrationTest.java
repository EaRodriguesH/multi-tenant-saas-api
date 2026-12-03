package com.earhickenbick.saas.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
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
import com.earhickenbick.saas.api.dto.ProjectDtos.ProjectResponse;
import com.earhickenbick.saas.api.dto.ProjectDtos.UpdateProjectRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.TenantExportResponse;
import com.earhickenbick.saas.core.plan.PlanTier;
import com.earhickenbick.saas.core.security.TenantRole;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

class AuditLgpdAndRateLimitIntegrationTest extends AbstractSaasIntegrationTest {

    @Test
    void shouldRecordImmutableAuditTrailAndFilterByActionAndTenant() throws Exception {
        AuthResponse tenantA = registerTenant(uniqueSlug("aud-a"), "Audit A", "a@aud.test", "StrongPass123!");
        AuthResponse tenantB = registerTenant(uniqueSlug("aud-b"), "Audit B", "b@aud.test", "StrongPass123!");

        ProjectResponse projectA = createProject(tenantA.accessToken(), "AUD-1", "Audited Project", "Initial");
        mockMvc.perform(put("/api/v1/projects/" + projectA.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateProjectRequest("Audited Updated", "v2", 0L))))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/projects/" + projectA.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken())))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/tenant/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements", is(4)));

        mockMvc.perform(get("/api/v1/tenant/audit-logs")
                        .param("action", "PROJECT_SOFT_DELETED")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].resourceId", is(projectA.id().toString())));

        // Tenant B only sees its own TENANT_CREATED entry
        mockMvc.perform(get("/api/v1/tenant/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantB.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements", is(1)))
                .andExpect(jsonPath("$.items[0].action", is("TENANT_CREATED")));
    }

    @Test
    void shouldExportFullTenantDataForLgpdWithoutLeakingOtherTenants() throws Exception {
        AuthResponse tenantA = registerTenant(uniqueSlug("lgpd-a"), "LGPD A", "a@lgpd.test", "StrongPass123!");
        AuthResponse tenantB = registerTenant(uniqueSlug("lgpd-b"), "LGPD B", "b@lgpd.test", "StrongPass123!");

        createProject(tenantA.accessToken(), "LGPD-A1", "Alpha Data", "Owned by A");
        createProject(tenantB.accessToken(), "LGPD-B1", "Beta Data", "Owned by B");
        inviteMember(tenantA.accessToken(), "guest@lgpd.test", TenantRole.MEMBER);

        MvcResult exportResult = mockMvc.perform(post("/api/v1/tenant/export")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken())))
                .andExpect(status().isOk())
                .andReturn();

        TenantExportResponse export = objectMapper.readValue(
                exportResult.getResponse().getContentAsString(),
                TenantExportResponse.class
        );

        assertThat(export.tenantId()).isEqualTo(tenantA.tenantId());
        assertThat(export.members()).hasSize(1);
        assertThat(export.projects()).hasSize(1);
        assertThat(export.projects().get(0).code()).isEqualTo("LGPD-A1");
        assertThat(export.invitations()).hasSize(1);
        assertThat(export.auditLogs()).extracting("action").contains("TENANT_CREATED", "PROJECT_CREATED", "MEMBER_INVITED", "TENANT_DATA_EXPORTED");
        assertThat(export.auditLogs()).allSatisfy(log -> assertThat(log.tenantId()).isEqualTo(tenantA.tenantId()));
    }

    @Test
    void shouldEnforcePerTenantRateLimitWithoutImpactingOtherTenants() throws Exception {
        AuthResponse tenantA = registerTenant(uniqueSlug("rl-a"), "Rate A", "a@rl.test", "StrongPass123!");
        AuthResponse tenantB = registerTenant(uniqueSlug("rl-b"), "Rate B", "b@rl.test", "StrongPass123!");

        int freeLimit = PlanTier.FREE.requestsPerMinute();
        for (int i = 0; i < freeLimit; i++) {
            mockMvc.perform(get("/api/v1/tenant/plan")
                            .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken())))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-RateLimit-Limit", String.valueOf(freeLimit)));
        }

        mockMvc.perform(get("/api/v1/tenant/plan")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken())))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode", is("RATE_LIMIT_EXCEEDED")));

        // Tenant B remains unaffected
        mockMvc.perform(get("/api/v1/tenant/plan")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantB.accessToken())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-RateLimit-Remaining", String.valueOf(freeLimit - 1)));
    }

    @Test
    void shouldRejectInvalidPaginationBounds() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("pag"), "Pag Corp", "owner@pag.test", "StrongPass123!");

        mockMvc.perform(get("/api/v1/projects")
                        .param("page", "-1")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("VALIDATION_ERROR")));

        mockMvc.perform(get("/api/v1/tenant/audit-logs")
                        .param("size", "500")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("VALIDATION_ERROR")));
    }

    @Test
    void shouldExposeHealthAndOpenApiEndpointsWithoutAuth() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")));

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi", notNullValue()))
                .andExpect(jsonPath("$.paths['/api/v1/projects']", notNullValue()));
    }

    @Test
    void shouldReturnPlanUsageSummary() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("plan"), "Plan Corp", "owner@plan.test", "StrongPass123!");
        createProject(owner.accessToken(), "PL-1", "Plan Project", null);
        inviteMember(owner.accessToken(), "pending@plan.test", TenantRole.MEMBER);

        mockMvc.perform(get("/api/v1/tenant/plan")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planTier", is("FREE")))
                .andExpect(jsonPath("$.activeProjects", is(1)))
                .andExpect(jsonPath("$.maxProjects", is(3)))
                .andExpect(jsonPath("$.activeMembers", is(1)))
                .andExpect(jsonPath("$.pendingInvitations", is(1)))
                .andExpect(jsonPath("$.maxMembers", is(3)))
                .andExpect(jsonPath("$.requestsPerMinute", greaterThanOrEqualTo(60)));
    }
}
