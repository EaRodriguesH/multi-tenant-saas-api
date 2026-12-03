package com.earhickenbick.saas.api.config;

import com.earhickenbick.saas.core.plan.KeyedRateLimiter;
import com.earhickenbick.saas.core.plan.TenantRateLimiter;
import com.earhickenbick.saas.core.security.JwtTokenService;
import com.earhickenbick.saas.core.security.PasswordPolicy;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CoreBeansConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public JwtTokenService jwtTokenService(SaasProperties properties, Clock clock) {
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(properties.getJwt().getSecretBase64().trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("JWT_SECRET must be valid Base64", ex);
        }
        return new JwtTokenService(
                decoded,
                properties.getJwt().getIssuer(),
                Duration.ofSeconds(properties.getJwt().getTtlSeconds()),
                clock
        );
    }

    @Bean
    public PasswordPolicy passwordPolicy(SaasProperties properties) {
        return new PasswordPolicy(properties.getSecurity().getBcryptStrength());
    }

    @Bean
    public TenantRateLimiter tenantRateLimiter(SaasProperties properties, Clock clock) {
        return new TenantRateLimiter(
                clock,
                Duration.ofSeconds(properties.getRateLimit().getWindowSeconds()),
                properties.getRateLimit().getMaxTrackedTenants()
        );
    }

    @Bean
    public KeyedRateLimiter publicAuthRateLimiter(SaasProperties properties, Clock clock) {
        return new KeyedRateLimiter(
                clock,
                Duration.ofSeconds(properties.getRateLimit().getWindowSeconds()),
                properties.getRateLimit().getMaxTrackedTenants()
        );
    }

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer strictJacksonCustomizer() {
        return builder -> builder.postConfigurer(mapper -> {
            mapper.coercionConfigFor(LogicalType.Integer)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
            mapper.coercionConfigFor(LogicalType.Textual)
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        });
    }

    @Bean
    public OpenAPI saasOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Multi-Tenant SaaS API")
                        .version("1.0.0")
                        .description("Multi-tenant SaaS API with Hibernate filter isolation, JWT/RBAC, plan quotas, immutable audit trail and LGPD export"))
                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .name("bearerAuth")
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }
}
