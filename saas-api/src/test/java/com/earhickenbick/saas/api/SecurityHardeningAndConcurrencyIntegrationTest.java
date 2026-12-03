package com.earhickenbick.saas.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.earhickenbick.saas.api.dto.AuthDtos.AuthResponse;
import com.earhickenbick.saas.api.dto.AuthDtos.LoginRequest;
import com.earhickenbick.saas.api.dto.AuthDtos.RegisterTenantRequest;
import com.earhickenbick.saas.api.dto.ProjectDtos.CreateProjectRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.AcceptInvitationRequest;
import com.earhickenbick.saas.core.security.TenantRole;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

class SecurityHardeningAndConcurrencyIntegrationTest extends AbstractSaasIntegrationTest {

    @Test
    void shouldRateLimitLoginAttemptsByAccountAndPublicAuthByIp() throws Exception {
        String slug = uniqueSlug("brute");
        registerTenant(slug, "Brute Corp", "victim@brute.test", "StrongPass123!");

        LoginRequest badLogin = new LoginRequest(slug, "victim@brute.test", "WrongPass999!");
        String loginJson = objectMapper.writeValueAsString(badLogin);

        // Account limit is 10/min
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginJson))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode", is("RATE_LIMIT_EXCEEDED")));

        // Public IP limit on /api/v1/invitations/accept is 20/min
        String acceptJson = objectMapper.writeValueAsString(
                new AcceptInvitationRequest("unknown-token-value-1234567890", "StrongPass123!"));
        for (int i = 0; i < 20; i++) {
            mockMvc.perform(post("/api/v1/invitations/accept")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(acceptJson))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/api/v1/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(acceptJson))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode", is("RATE_LIMIT_EXCEEDED")));

        // Public IP limit on /api/v1/auth/register-tenant is 20/min (1 already consumed above)
        for (int i = 0; i < 19; i++) {
            RegisterTenantRequest reg = new RegisterTenantRequest(
                    uniqueSlug("rlreg" + i), "RL Reg " + i, "o" + i + "@rlreg.test", "StrongPass123!");
            mockMvc.perform(post("/api/v1/auth/register-tenant")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(reg)))
                    .andExpect(status().isCreated());
        }
        RegisterTenantRequest overflowReg = new RegisterTenantRequest(
                uniqueSlug("rlreg-over"), "Overflow", "over@rlreg.test", "StrongPass123!");
        mockMvc.perform(post("/api/v1/auth/register-tenant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(overflowReg)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode", is("RATE_LIMIT_EXCEEDED")));
    }

    @Test
    void shouldAnonymizeMemberForLgpdAndInvalidateActiveToken() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("anon"), "Anon Corp", "owner@anon.test", "StrongPass123!");
        AuthResponse admin = acceptInvitation(
                inviteMember(owner.accessToken(), "admin@anon.test", TenantRole.ADMIN).invitationToken(),
                "AdminPass123!"
        );
        AuthResponse member = acceptInvitation(
                inviteMember(owner.accessToken(), "pii@anon.test", TenantRole.MEMBER).invitationToken(),
                "MemberPass123!"
        );

        // ADMIN cannot anonymize
        mockMvc.perform(post("/api/v1/members/" + member.userId() + "/anonymize")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin.accessToken())))
                .andExpect(status().isForbidden());

        // Cannot anonymize last OWNER
        mockMvc.perform(post("/api/v1/members/" + owner.userId() + "/anonymize")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("OPTIMISTIC_CONFLICT")));

        // OWNER anonymizes member
        String expectedEmail = "anon-" + member.userId() + "@redacted.local";
        mockMvc.perform(post("/api/v1/members/" + member.userId() + "/anonymize")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email", is(expectedEmail)))
                .andExpect(jsonPath("$.active", is(false)));

        // Anonymized member's existing JWT is rejected immediately
        mockMvc.perform(get("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(member.accessToken())))
                .andExpect(status().isUnauthorized());

        // Audit trail records MEMBER_ANONYMIZED
        mockMvc.perform(get("/api/v1/tenant/audit-logs")
                        .param("action", "MEMBER_ANONYMIZED")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements", is(1)));
    }

    @Test
    void shouldEnforceFreePlanProjectQuotaUnderConcurrentCreation() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("conc"), "Conc Corp", "owner@conc.test", "StrongPass123!");

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                CreateProjectRequest req = new CreateProjectRequest("CONC-" + idx, "Concurrent " + idx, null);
                return mockMvc.perform(post("/api/v1/projects")
                                .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            }));
        }

        ready.await();
        start.countDown();

        int created = 0;
        int quotaExceeded = 0;
        for (Future<Integer> future : futures) {
            int statusCode = future.get();
            if (statusCode == 201) {
                created++;
            } else if (statusCode == 422) {
                quotaExceeded++;
            } else {
                throw new AssertionError("Unexpected HTTP status under concurrent quota test: " + statusCode);
            }
        }
        pool.shutdownNow();

        assertThat(created).isEqualTo(3);
        assertThat(quotaExceeded).isEqualTo(7);

        mockMvc.perform(get("/api/v1/tenant/plan")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeProjects", is(3)));
    }
}
