package com.earhickenbick.saas.api.config;

import com.earhickenbick.saas.core.plan.KeyedRateLimiter;
import com.earhickenbick.saas.core.plan.TenantRateLimiter;
import com.earhickenbick.saas.core.security.JwtTokenService;
import com.earhickenbick.saas.persistence.repository.TenantRepository;
import com.earhickenbick.saas.persistence.repository.UserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtTokenService jwtTokenService,
            UserRepository userRepository,
            TenantRepository tenantRepository,
            TenantRateLimiter rateLimiter,
            KeyedRateLimiter publicAuthRateLimiter,
            SaasProperties properties,
            ProblemDetailWriter problemDetailWriter
    ) throws Exception {
        PublicEndpointRateLimitFilter publicRateLimitFilter = new PublicEndpointRateLimitFilter(
                publicAuthRateLimiter,
                properties.getRateLimit().getPublicAuthPerMinute(),
                problemDetailWriter
        );
        JwtTenantAuthFilter jwtFilter = new JwtTenantAuthFilter(jwtTokenService, userRepository, problemDetailWriter);
        TenantRateLimitFilter rateLimitFilter = new TenantRateLimitFilter(rateLimiter, tenantRepository, problemDetailWriter);

        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/api/v1/auth/**",
                                "/api/v1/invitations/accept",
                                "/actuator/health/**",
                                "/actuator/info",
                                "/v3/api-docs/**",
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/error"
                        ).permitAll()
                        .anyRequest().authenticated()
                )
                .exceptionHandling(eh -> eh
                        .authenticationEntryPoint((req, res, ex) ->
                                problemDetailWriter.write(req, res, HttpStatus.UNAUTHORIZED, "Unauthorized", "Authentication required", "UNAUTHORIZED"))
                        .accessDeniedHandler((req, res, ex) ->
                                problemDetailWriter.write(req, res, HttpStatus.FORBIDDEN, "Forbidden", "Insufficient permissions", "FORBIDDEN"))
                )
                .addFilterBefore(publicRateLimitFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(jwtFilter, PublicEndpointRateLimitFilter.class)
                .addFilterAfter(rateLimitFilter, JwtTenantAuthFilter.class)
                .build();
    }
}
