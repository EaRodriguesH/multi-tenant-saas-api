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

import com.earhickenbick.saas.api.config.JwtTenantAuthFilter;
import com.earhickenbick.saas.api.dto.AuthDtos.AuthResponse;
import com.earhickenbick.saas.api.dto.AuthDtos.LoginRequest;
import com.earhickenbick.saas.api.dto.AuthDtos.RegisterTenantRequest;
import com.earhickenbick.saas.api.dto.ProjectDtos.ProjectResponse;
import com.earhickenbick.saas.api.dto.ProjectDtos.UpdateProjectRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.UpdateMemberRoleRequest;
import com.earhickenbick.saas.core.security.TenantRole;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

class AuthAndTenantIsolationIntegrationTest extends AbstractSaasIntegrationTest {

    @Test
    void shouldRegisterTenantAndAllowSubsequentLogin() throws Exception {
        String slug = uniqueSlug("acme");
        AuthResponse reg = registerTenant(slug, "Acme Corp", "owner@acme.test", "StrongPass123!");

        LoginRequest login = new LoginRequest(slug, "owner@acme.test", "StrongPass123!");
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId", is(reg.tenantId().toString())))
                .andExpect(jsonPath("$.role", is("OWNER")))
                .andExpect(jsonPath("$.planTier", is("FREE")));
    }

    @Test
    void shouldRejectDuplicateTenantSlug() throws Exception {
        String slug = uniqueSlug("dup");
        registerTenant(slug, "First Tenant", "first@dup.test", "StrongPass123!");

        RegisterTenantRequest second = new RegisterTenantRequest(slug, "Second Tenant", "second@dup.test", "StrongPass123!");
        mockMvc.perform(post("/api/v1/auth/register-tenant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(second)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("DUPLICATE_RESOURCE")));
    }

    @Test
    void shouldRejectInvalidLoginCredentialsWithoutLeakingExistence() throws Exception {
        String slug = uniqueSlug("auth");
        registerTenant(slug, "Auth Tenant", "user@auth.test", "StrongPass123!");

        LoginRequest wrongPass = new LoginRequest(slug, "user@auth.test", "WrongPass999!");
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(wrongPass)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode", is("INVALID_CREDENTIALS")));

        LoginRequest unknownTenant = new LoginRequest("nonexistent-tenant", "user@auth.test", "StrongPass123!");
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unknownTenant)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode", is("INVALID_CREDENTIALS")));
    }

    @Test
    void shouldRejectUnauthenticatedAndTamperedTokenRequests() throws Exception {
        mockMvc.perform(get("/api/v1/projects"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode", is("UNAUTHORIZED")));

        mockMvc.perform(get("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tampered.jwt.token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode", is("INVALID_TOKEN")));
    }

    @Test
    void shouldRejectMismatchedOrMalformedTenantHeader() throws Exception {
        AuthResponse tenantA = registerTenant(uniqueSlug("hdr-a"), "Header A", "a@hdr.test", "StrongPass123!");
        AuthResponse tenantB = registerTenant(uniqueSlug("hdr-b"), "Header B", "b@hdr.test", "StrongPass123!");

        mockMvc.perform(get("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken()))
                        .header(JwtTenantAuthFilter.TENANT_HEADER, tenantB.tenantId().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode", is("TENANT_MISMATCH")));

        mockMvc.perform(get("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken()))
                        .header(JwtTenantAuthFilter.TENANT_HEADER, "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("INVALID_TENANT_HEADER")));

        mockMvc.perform(get("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken()))
                        .header(JwtTenantAuthFilter.TENANT_HEADER, tenantA.tenantId().toString()))
                .andExpect(status().isOk());
    }

    @Test
    void shouldPreventIdorAcrossTenantsOnProjectReadUpdateDelete() throws Exception {
        AuthResponse tenantA = registerTenant(uniqueSlug("iso-a"), "Iso A", "a@iso.test", "StrongPass123!");
        AuthResponse tenantB = registerTenant(uniqueSlug("iso-b"), "Iso B", "b@iso.test", "StrongPass123!");

        ProjectResponse projectA = createProject(tenantA.accessToken(), "PRJ-A1", "Alpha Secret", "Confidential");

        mockMvc.perform(get("/api/v1/projects/" + projectA.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantB.accessToken())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("RESOURCE_NOT_FOUND")));

        UpdateProjectRequest updateAttempt = new UpdateProjectRequest("Hijacked Name", "Hacked", 0L);
        mockMvc.perform(put("/api/v1/projects/" + projectA.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantB.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateAttempt)))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/v1/projects/" + projectA.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantB.accessToken())))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantB.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)));

        mockMvc.perform(get("/api/v1/projects/" + projectA.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("Alpha Secret")));
    }

    @Test
    void shouldPreventCrossTenantMemberRoleTampering() throws Exception {
        AuthResponse tenantA = registerTenant(uniqueSlug("mem-a"), "Mem A", "a@mem.test", "StrongPass123!");
        AuthResponse tenantB = registerTenant(uniqueSlug("mem-b"), "Mem B", "b@mem.test", "StrongPass123!");

        UpdateMemberRoleRequest req = new UpdateMemberRoleRequest(TenantRole.MEMBER);
        mockMvc.perform(patch("/api/v1/members/" + tenantA.userId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantB.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRejectUnknownJsonFields() throws Exception {
        String rawJson = """
                {
                  "tenantSlug": "unk-test",
                  "tenantName": "Unknown Field Corp",
                  "ownerEmail": "owner@unk.test",
                  "password": "StrongPass123!",
                  "planTier": "ENTERPRISE"
                }
                """;
        mockMvc.perform(post("/api/v1/auth/register-tenant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rawJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("MALFORMED_JSON")));
    }
}
