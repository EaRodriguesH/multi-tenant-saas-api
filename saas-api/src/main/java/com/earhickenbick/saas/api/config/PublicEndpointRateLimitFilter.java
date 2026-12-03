package com.earhickenbick.saas.api.config;

import com.earhickenbick.saas.core.plan.KeyedRateLimiter;
import com.earhickenbick.saas.core.plan.TenantRateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

public class PublicEndpointRateLimitFilter extends OncePerRequestFilter {

    private static final Set<String> PROTECTED_PATHS = Set.of(
            "/api/v1/auth/login",
            "/api/v1/auth/register-tenant",
            "/api/v1/invitations/accept"
    );

    private final KeyedRateLimiter rateLimiter;
    private final int limitPerWindow;
    private final ProblemDetailWriter problemDetailWriter;

    public PublicEndpointRateLimitFilter(
            KeyedRateLimiter rateLimiter,
            int limitPerWindow,
            ProblemDetailWriter problemDetailWriter
    ) {
        this.rateLimiter = rateLimiter;
        this.limitPerWindow = limitPerWindow;
        this.problemDetailWriter = problemDetailWriter;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!HttpMethod.POST.matches(request.getMethod()) || !PROTECTED_PATHS.contains(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        String remoteAddr = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
        String key = "ip:" + remoteAddr + ":" + path;
        TenantRateLimiter.Decision decision = rateLimiter.tryConsume(key, limitPerWindow);

        response.setHeader("X-RateLimit-Limit", String.valueOf(limitPerWindow));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));

        if (!decision.allowed()) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(decision.retryAfterSeconds()));
            problemDetailWriter.write(
                    request,
                    response,
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too Many Requests",
                    "Too many requests from this IP to " + path,
                    "RATE_LIMIT_EXCEEDED"
            );
            return;
        }

        filterChain.doFilter(request, response);
    }
}
