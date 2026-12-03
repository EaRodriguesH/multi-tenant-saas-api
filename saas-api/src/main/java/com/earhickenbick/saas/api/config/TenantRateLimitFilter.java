package com.earhickenbick.saas.api.config;

import com.earhickenbick.saas.core.context.TenantContext;
import com.earhickenbick.saas.core.plan.TenantRateLimiter;
import com.earhickenbick.saas.persistence.entity.TenantEntity;
import com.earhickenbick.saas.persistence.repository.TenantRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

public class TenantRateLimitFilter extends OncePerRequestFilter {

    private final TenantRateLimiter rateLimiter;
    private final TenantRepository tenantRepository;
    private final ProblemDetailWriter problemDetailWriter;

    public TenantRateLimitFilter(
            TenantRateLimiter rateLimiter,
            TenantRepository tenantRepository,
            ProblemDetailWriter problemDetailWriter
    ) {
        this.rateLimiter = rateLimiter;
        this.tenantRepository = tenantRepository;
        this.problemDetailWriter = problemDetailWriter;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        Optional<UUID> tenantIdOpt = TenantContext.currentTenantId();
        if (tenantIdOpt.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }

        UUID tenantId = tenantIdOpt.get();
        TenantEntity tenant = tenantRepository.findById(tenantId).orElse(null);
        if (tenant == null) {
            problemDetailWriter.write(request, response, HttpStatus.UNAUTHORIZED, "Unauthorized", "Tenant not found", "TENANT_NOT_FOUND");
            return;
        }

        int limit = tenant.getPlanTier().requestsPerMinute();
        TenantRateLimiter.Decision decision = rateLimiter.tryConsume(tenantId, limit);
        response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));

        if (!decision.allowed()) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(decision.retryAfterSeconds()));
            problemDetailWriter.write(
                    request,
                    response,
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too Many Requests",
                    "Tenant rate limit exceeded for plan " + tenant.getPlanTier().name(),
                    "RATE_LIMIT_EXCEEDED"
            );
            return;
        }

        filterChain.doFilter(request, response);
    }
}
