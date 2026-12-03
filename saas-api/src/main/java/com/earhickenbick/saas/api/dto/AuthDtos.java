package com.earhickenbick.saas.api.dto;

import com.earhickenbick.saas.core.plan.PlanTier;
import com.earhickenbick.saas.core.security.TenantRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterTenantRequest(
            @NotBlank @Size(min = 3, max = 64)
            @Pattern(regexp = "^[a-z0-9][a-z0-9-]{1,62}[a-z0-9]$", message = "slug must be lowercase alphanumeric with hyphens")
            String tenantSlug,
            @NotBlank @Size(min = 2, max = 120)
            String tenantName,
            @NotBlank @Email @Size(max = 160)
            String ownerEmail,
            @NotBlank @Size(min = 8, max = 72)
            String password
    ) {
    }

    public record LoginRequest(
            @NotBlank @Size(min = 3, max = 64)
            String tenantSlug,
            @NotBlank @Email @Size(max = 160)
            String email,
            @NotBlank @Size(min = 1, max = 72)
            String password
    ) {
    }

    public record AuthResponse(
            String accessToken,
            String tokenType,
            UUID userId,
            UUID tenantId,
            String tenantSlug,
            String email,
            TenantRole role,
            PlanTier planTier
    ) {
    }
}
