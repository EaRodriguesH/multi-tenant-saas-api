package com.earhickenbick.saas.api;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.earhickenbick.saas.api.dto.AuthDtos.AuthResponse;
import com.earhickenbick.saas.api.dto.AuthDtos.RegisterTenantRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.CreateInvitationRequest;
import com.earhickenbick.saas.core.security.JwtTokenService;
import com.earhickenbick.saas.core.security.TenantPrincipal;
import com.earhickenbick.saas.core.security.TenantRole;
import com.earhickenbick.saas.persistence.entity.UserEntity;
import com.earhickenbick.saas.persistence.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

class EdgeCasesAndSecurityValidationIntegrationTest extends AbstractSaasIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Value("${saas.jwt.secret-base64}")
    private String jwtSecretBase64;

    @Value("${saas.jwt.issuer}")
    private String jwtIssuer;

    @Test
    void shouldRejectDuplicatePendingInvitationAndExistingMemberInvitation() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("dupinv"), "DupInv Corp", "owner@dupinv.test", "StrongPass123!");
        inviteMember(owner.accessToken(), "pending@dupinv.test", TenantRole.MEMBER);

        mockMvc.perform(post("/api/v1/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateInvitationRequest("pending@dupinv.test", TenantRole.MEMBER))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("DUPLICATE_RESOURCE")));

        mockMvc.perform(post("/api/v1/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateInvitationRequest("owner@dupinv.test", TenantRole.ADMIN))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("DUPLICATE_RESOURCE")));
    }

    @Test
    void shouldRejectWeakPasswordOnTenantRegistration() throws Exception {
        RegisterTenantRequest req = new RegisterTenantRequest(uniqueSlug("weak"), "Weak Corp", "o@weak.test", "short");
        mockMvc.perform(post("/api/v1/auth/register-tenant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("VALIDATION_ERROR")));
    }

    @Test
    void shouldRejectExpiredJwtToken() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("exp"), "Exp Corp", "o@exp.test", "StrongPass123!");
        Clock pastClock = Clock.fixed(Instant.now().minusSeconds(7200), ZoneOffset.UTC);
        JwtTokenService expiredIssuer = new JwtTokenService(
                Base64.getDecoder().decode(jwtSecretBase64),
                jwtIssuer,
                Duration.ofSeconds(60),
                pastClock
        );
        String expiredToken = expiredIssuer.issueToken(new TenantPrincipal(
                owner.userId(), owner.tenantId(), owner.tenantSlug(), owner.email(), owner.role()
        ));

        mockMvc.perform(get("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(expiredToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode", is("INVALID_TOKEN")));
    }

    @Test
    void shouldRejectTokenWhenUserIsDeactivated() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("deact"), "Deact Corp", "o@deact.test", "StrongPass123!");
        UserEntity user = userRepository.findByIdAndTenantId(owner.userId(), owner.tenantId()).orElseThrow();
        user.deactivate();
        userRepository.saveAndFlush(user);

        mockMvc.perform(get("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode", is("INVALID_TOKEN")));
    }

    @Test
    void shouldIsolateInvitationsListBetweenTenants() throws Exception {
        AuthResponse tenantA = registerTenant(uniqueSlug("inva"), "Inv A", "a@inva.test", "StrongPass123!");
        AuthResponse tenantB = registerTenant(uniqueSlug("invb"), "Inv B", "b@invb.test", "StrongPass123!");

        inviteMember(tenantA.accessToken(), "user-a@inva.test", TenantRole.MEMBER);
        inviteMember(tenantB.accessToken(), "user-b@invb.test", TenantRole.MEMBER);

        mockMvc.perform(get("/api/v1/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tenantA.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].email", is("user-a@inva.test")));
    }

    @Test
    void shouldRejectInvalidUuidPathParameterAndSortDirection() throws Exception {
        AuthResponse owner = registerTenant(uniqueSlug("badp"), "BadP Corp", "o@badp.test", "StrongPass123!");

        mockMvc.perform(get("/api/v1/projects/not-a-uuid")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("INVALID_PARAMETER")));

        mockMvc.perform(get("/api/v1/projects")
                        .param("direction", "sideways")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner.accessToken())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("VALIDATION_ERROR")));
    }
}
