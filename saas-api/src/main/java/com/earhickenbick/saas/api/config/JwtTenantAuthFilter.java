package com.earhickenbick.saas.api.config;

import com.earhickenbick.saas.core.context.TenantContext;
import com.earhickenbick.saas.core.exception.SaasExceptions.InvalidTokenException;
import com.earhickenbick.saas.core.security.JwtTokenService;
import com.earhickenbick.saas.core.security.TenantPrincipal;
import com.earhickenbick.saas.persistence.entity.UserEntity;
import com.earhickenbick.saas.persistence.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class JwtTenantAuthFilter extends OncePerRequestFilter {

    public static final String TENANT_HEADER = "X-Tenant-Id";

    private final JwtTokenService jwtTokenService;
    private final UserRepository userRepository;
    private final ProblemDetailWriter problemDetailWriter;

    public JwtTenantAuthFilter(
            JwtTokenService jwtTokenService,
            UserRepository userRepository,
            ProblemDetailWriter problemDetailWriter
    ) {
        this.jwtTokenService = jwtTokenService;
        this.userRepository = userRepository;
        this.problemDetailWriter = problemDetailWriter;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authHeader.substring(7).trim();
        TenantPrincipal tokenPrincipal;
        try {
            tokenPrincipal = jwtTokenService.verify(token);
        } catch (InvalidTokenException ex) {
            problemDetailWriter.write(request, response, HttpStatus.UNAUTHORIZED, "Unauthorized", ex.getMessage(), "INVALID_TOKEN");
            return;
        }

        String claimedTenantHeader = request.getHeader(TENANT_HEADER);
        if (claimedTenantHeader != null && !claimedTenantHeader.isBlank()) {
            UUID headerTenantId;
            try {
                headerTenantId = UUID.fromString(claimedTenantHeader.trim());
            } catch (IllegalArgumentException ex) {
                problemDetailWriter.write(request, response, HttpStatus.BAD_REQUEST, "Bad Request", "Invalid X-Tenant-Id header format", "INVALID_TENANT_HEADER");
                return;
            }
            if (!headerTenantId.equals(tokenPrincipal.tenantId())) {
                problemDetailWriter.write(request, response, HttpStatus.FORBIDDEN, "Forbidden",
                        "X-Tenant-Id header does not match authenticated tenant token", "TENANT_MISMATCH");
                return;
            }
        }

        UserEntity liveUser = userRepository.findByIdAndTenantId(tokenPrincipal.userId(), tokenPrincipal.tenantId())
                .filter(UserEntity::isActive)
                .orElse(null);
        if (liveUser == null) {
            problemDetailWriter.write(request, response, HttpStatus.UNAUTHORIZED, "Unauthorized",
                    "User account is inactive or no longer belongs to this tenant", "INVALID_TOKEN");
            return;
        }

        TenantPrincipal effectivePrincipal = new TenantPrincipal(
                liveUser.getId(),
                liveUser.getTenantId(),
                tokenPrincipal.tenantSlug(),
                liveUser.getEmail(),
                liveUser.getRole()
        );

        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_" + effectivePrincipal.role().name()));
        effectivePrincipal.role().permissions()
                .forEach(p -> authorities.add(new SimpleGrantedAuthority("PERM_" + p.name())));

        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(effectivePrincipal, null, authorities);
        SecurityContextHolder.getContext().setAuthentication(auth);

        try (TenantContext.Scope ignored = TenantContext.open(effectivePrincipal)) {
            filterChain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
            TenantContext.clear();
        }
    }
}
