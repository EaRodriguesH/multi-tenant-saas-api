package com.earhickenbick.saas.core.context;

import com.earhickenbick.saas.core.security.TenantPrincipal;
import java.util.Optional;
import java.util.UUID;

public final class TenantContext {

    private static final ThreadLocal<TenantPrincipal> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static Scope open(TenantPrincipal principal) {
        TenantPrincipal previous = CURRENT.get();
        CURRENT.set(principal);
        return new Scope(previous);
    }

    public static Optional<TenantPrincipal> currentPrincipal() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static Optional<UUID> currentTenantId() {
        TenantPrincipal principal = CURRENT.get();
        return principal == null ? Optional.empty() : Optional.of(principal.tenantId());
    }

    public static TenantPrincipal requirePrincipal() {
        TenantPrincipal principal = CURRENT.get();
        if (principal == null) {
            throw new IllegalStateException("No tenant context bound to current thread");
        }
        return principal;
    }

    public static UUID requireTenantId() {
        return requirePrincipal().tenantId();
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static final class Scope implements AutoCloseable {
        private final TenantPrincipal previous;
        private boolean closed;

        private Scope(TenantPrincipal previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                if (previous == null) {
                    CURRENT.remove();
                } else {
                    CURRENT.set(previous);
                }
            }
        }
    }
}
