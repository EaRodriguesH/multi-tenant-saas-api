package com.earhickenbick.saas.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.earhickenbick.saas.api.dto.AuthDtos.AuthResponse;
import com.earhickenbick.saas.api.dto.AuthDtos.RegisterTenantRequest;
import com.earhickenbick.saas.api.dto.ProjectDtos.CreateProjectRequest;
import com.earhickenbick.saas.api.dto.ProjectDtos.ProjectResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.AcceptInvitationRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.CreateInvitationRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.InvitationCreatedResponse;
import com.earhickenbick.saas.core.plan.KeyedRateLimiter;
import com.earhickenbick.saas.core.plan.TenantRateLimiter;
import com.earhickenbick.saas.core.security.TenantRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AbstractSaasIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected TenantRateLimiter tenantRateLimiter;

    @Autowired
    protected KeyedRateLimiter publicAuthRateLimiter;

    @BeforeEach
    void resetRateLimiter() {
        tenantRateLimiter.clearAll();
        publicAuthRateLimiter.clearAll();
    }

    protected String uniqueSlug(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    protected AuthResponse registerTenant(String slug, String name, String email, String password) throws Exception {
        RegisterTenantRequest req = new RegisterTenantRequest(slug, name, email, password);
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register-tenant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AuthResponse.class);
    }

    protected ProjectResponse createProject(String token, String code, String name, String description) throws Exception {
        CreateProjectRequest req = new CreateProjectRequest(code, name, description);
        MvcResult result = mockMvc.perform(post("/api/v1/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), ProjectResponse.class);
    }

    protected InvitationCreatedResponse inviteMember(String token, String email, TenantRole role) throws Exception {
        CreateInvitationRequest req = new CreateInvitationRequest(email, role);
        MvcResult result = mockMvc.perform(post("/api/v1/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), InvitationCreatedResponse.class);
    }

    protected AuthResponse acceptInvitation(String invitationToken, String password) throws Exception {
        AcceptInvitationRequest req = new AcceptInvitationRequest(invitationToken, password);
        MvcResult result = mockMvc.perform(post("/api/v1/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AuthResponse.class);
    }

    protected static String bearer(String token) {
        return "Bearer " + token;
    }
}
