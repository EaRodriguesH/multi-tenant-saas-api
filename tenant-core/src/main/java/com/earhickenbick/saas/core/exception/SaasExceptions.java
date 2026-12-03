package com.earhickenbick.saas.core.exception;

public final class SaasExceptions {

    private SaasExceptions() {
    }

    public static class InvalidCredentialsException extends SaasDomainException {
        public InvalidCredentialsException(String message) {
            super("INVALID_CREDENTIALS", message);
        }
    }

    public static class InvalidTokenException extends SaasDomainException {
        public InvalidTokenException(String message) {
            super("INVALID_TOKEN", message);
        }
    }

    public static class ForbiddenOperationException extends SaasDomainException {
        public ForbiddenOperationException(String message) {
            super("FORBIDDEN", message);
        }
    }

    public static class TenantIsolationViolationException extends SaasDomainException {
        public TenantIsolationViolationException(String message) {
            super("TENANT_ISOLATION_VIOLATION", message);
        }
    }

    public static class ResourceNotFoundException extends SaasDomainException {
        public ResourceNotFoundException(String message) {
            super("RESOURCE_NOT_FOUND", message);
        }
    }

    public static class DuplicateResourceException extends SaasDomainException {
        public DuplicateResourceException(String message) {
            super("DUPLICATE_RESOURCE", message);
        }
    }

    public static class OptimisticConflictException extends SaasDomainException {
        public OptimisticConflictException(String message) {
            super("OPTIMISTIC_CONFLICT", message);
        }
    }

    public static class QuotaExceededException extends SaasDomainException {
        public QuotaExceededException(String message) {
            super("QUOTA_EXCEEDED", message);
        }
    }

    public static class RateLimitExceededException extends SaasDomainException {
        private final long retryAfterSeconds;

        public RateLimitExceededException(String message, long retryAfterSeconds) {
            super("RATE_LIMIT_EXCEEDED", message);
            this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
        }

        public long retryAfterSeconds() {
            return retryAfterSeconds;
        }
    }

    public static class ValidationDomainException extends SaasDomainException {
        public ValidationDomainException(String message) {
            super("VALIDATION_ERROR", message);
        }
    }
}
