package com.earhickenbick.saas.api.service;

import com.earhickenbick.saas.api.config.SaasProperties;
import com.earhickenbick.saas.api.dto.AuthDtos.AuthResponse;
import com.earhickenbick.saas.api.dto.AuthDtos.LoginRequest;
import com.earhickenbick.saas.api.dto.AuthDtos.RegisterTenantRequest;
import com.earhickenbick.saas.core.exception.SaasExceptions.DuplicateResourceException;
import com.earhickenbick.saas.core.exception.SaasExceptions.InvalidCredentialsException;
import com.earhickenbick.saas.core.exception.SaasExceptions.RateLimitExceededException;
import com.earhickenbick.saas.core.plan.KeyedRateLimiter;
import com.earhickenbick.saas.core.plan.PlanTier;
import com.earhickenbick.saas.core.plan.TenantRateLimiter;
import com.earhickenbick.saas.core.security.JwtTokenService;
import com.earhickenbick.saas.core.security.PasswordPolicy;
import com.earhickenbick.saas.core.security.TenantPrincipal;
import com.earhickenbick.saas.core.security.TenantRole;
import com.earhickenbick.saas.persistence.entity.TenantEntity;
import com.earhickenbick.saas.persistence.entity.UserEntity;
import com.earhickenbick.saas.persistence.repository.TenantRepository;
import com.earhickenbick.saas.persistence.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final PasswordPolicy passwordPolicy;
    private final JwtTokenService jwtTokenService;
    private final AuditService auditService;
    private final KeyedRateLimiter publicAuthRateLimiter;
    private final SaasProperties properties;
    private final Clock clock;

    public AuthService(
            TenantRepository tenantRepository,
            UserRepository userRepository,
            PasswordPolicy passwordPolicy,
            JwtTokenService jwtTokenService,
            AuditService auditService,
            KeyedRateLimiter publicAuthRateLimiter,
            SaasProperties properties,
            Clock clock
    ) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.passwordPolicy = passwordPolicy;
        this.jwtTokenService = jwtTokenService;
        this.auditService = auditService;
        this.publicAuthRateLimiter = publicAuthRateLimiter;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public AuthResponse registerTenant(RegisterTenantRequest request) {
        String slug = request.tenantSlug().trim().toLowerCase(Locale.ROOT);
        String email = request.ownerEmail().trim().toLowerCase(Locale.ROOT);
        String tenantName = request.tenantName().trim();

        if (tenantRepository.existsBySlug(slug)) {
            throw new DuplicateResourceException("Tenant slug already exists: " + slug);
        }

        String passwordHash = passwordPolicy.hashPassword(request.password());
        Instant now = clock.instant();

        TenantEntity tenant = new TenantEntity(UUID.randomUUID(), slug, tenantName, PlanTier.FREE, now);
        tenantRepository.saveAndFlush(tenant);

        UserEntity owner = new UserEntity(UUID.randomUUID(), tenant.getId(), email, passwordHash, TenantRole.OWNER, now);
        userRepository.saveAndFlush(owner);

        auditService.record(
                tenant.getId(),
                owner.getId(),
                owner.getEmail(),
                "TENANT_CREATED",
                "TENANT",
                tenant.getId().toString(),
                Map.of("slug", tenant.getSlug(), "planTier", tenant.getPlanTier().name())
        );

        TenantPrincipal principal = new TenantPrincipal(owner.getId(), tenant.getId(), tenant.getSlug(), owner.getEmail(), owner.getRole());
        String token = jwtTokenService.issueToken(principal);
        return new AuthResponse(token, "Bearer", owner.getId(), tenant.getId(), tenant.getSlug(), owner.getEmail(), owner.getRole(), tenant.getPlanTier());
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String slug = request.tenantSlug().trim().toLowerCase(Locale.ROOT);
        String email = request.email().trim().toLowerCase(Locale.ROOT);

        String accountKey = "login:" + slug + ":" + email;
        TenantRateLimiter.Decision decision = publicAuthRateLimiter.tryConsume(
                accountKey,
                properties.getRateLimit().getLoginAccountPerMinute()
        );
        if (!decision.allowed()) {
            throw new RateLimitExceededException(
                    "Too many login attempts for this account",
                    decision.retryAfterSeconds()
            );
        }

        TenantEntity tenant = tenantRepository.findBySlug(slug).orElse(null);
        if (tenant == null) {
            passwordPolicy.simulateHashComparison();
            throw new InvalidCredentialsException("Invalid tenant, email or password");
        }

        UserEntity user = userRepository.findByTenantIdAndEmail(tenant.getId(), email)
                .filter(UserEntity::isActive)
                .orElse(null);
        if (user == null || !passwordPolicy.matches(request.password(), user.getPasswordHash())) {
            if (user == null) {
                passwordPolicy.simulateHashComparison();
            }
            throw new InvalidCredentialsException("Invalid tenant, email or password");
        }

        TenantPrincipal principal = new TenantPrincipal(user.getId(), tenant.getId(), tenant.getSlug(), user.getEmail(), user.getRole());
        String token = jwtTokenService.issueToken(principal);
        return new AuthResponse(token, "Bearer", user.getId(), tenant.getId(), tenant.getSlug(), user.getEmail(), user.getRole(), tenant.getPlanTier());
    }
}
