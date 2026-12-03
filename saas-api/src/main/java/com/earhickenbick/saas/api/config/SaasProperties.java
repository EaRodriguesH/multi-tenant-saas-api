package com.earhickenbick.saas.api.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "saas")
public class SaasProperties {

    @Valid
    private Jwt jwt = new Jwt();
    @Valid
    private Invitation invitation = new Invitation();
    @Valid
    private Security security = new Security();
    @Valid
    private RateLimit rateLimit = new RateLimit();

    public Jwt getJwt() {
        return jwt;
    }

    public void setJwt(Jwt jwt) {
        this.jwt = jwt;
    }

    public Invitation getInvitation() {
        return invitation;
    }

    public void setInvitation(Invitation invitation) {
        this.invitation = invitation;
    }

    public Security getSecurity() {
        return security;
    }

    public void setSecurity(Security security) {
        this.security = security;
    }

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public void setRateLimit(RateLimit rateLimit) {
        this.rateLimit = rateLimit;
    }

    public static class Jwt {
        @NotBlank(message = "JWT_SECRET must be set to a base64-encoded secret of at least 32 bytes")
        private String secretBase64;
        @NotBlank
        private String issuer = "multi-tenant-saas-api";
        @Min(60)
        @Max(86400)
        private long ttlSeconds = 3600;

        public String getSecretBase64() {
            return secretBase64;
        }

        public void setSecretBase64(String secretBase64) {
            this.secretBase64 = secretBase64;
        }

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }

        public long getTtlSeconds() {
            return ttlSeconds;
        }

        public void setTtlSeconds(long ttlSeconds) {
            this.ttlSeconds = ttlSeconds;
        }
    }

    public static class Invitation {
        @Min(1)
        @Max(720)
        private long ttlHours = 72;

        public long getTtlHours() {
            return ttlHours;
        }

        public void setTtlHours(long ttlHours) {
            this.ttlHours = ttlHours;
        }
    }

    public static class Security {
        @Min(4)
        @Max(14)
        private int bcryptStrength = 10;

        public int getBcryptStrength() {
            return bcryptStrength;
        }

        public void setBcryptStrength(int bcryptStrength) {
            this.bcryptStrength = bcryptStrength;
        }
    }

    public static class RateLimit {
        @Min(1)
        @Max(3600)
        private long windowSeconds = 60;
        @Min(1)
        @Max(1_000_000)
        private int maxTrackedTenants = 10_000;
        @Min(1)
        @Max(10_000)
        private int publicAuthPerMinute = 20;
        @Min(1)
        @Max(10_000)
        private int loginAccountPerMinute = 10;

        public long getWindowSeconds() {
            return windowSeconds;
        }

        public void setWindowSeconds(long windowSeconds) {
            this.windowSeconds = windowSeconds;
        }

        public int getMaxTrackedTenants() {
            return maxTrackedTenants;
        }

        public void setMaxTrackedTenants(int maxTrackedTenants) {
            this.maxTrackedTenants = maxTrackedTenants;
        }

        public int getPublicAuthPerMinute() {
            return publicAuthPerMinute;
        }

        public void setPublicAuthPerMinute(int publicAuthPerMinute) {
            this.publicAuthPerMinute = publicAuthPerMinute;
        }

        public int getLoginAccountPerMinute() {
            return loginAccountPerMinute;
        }

        public void setLoginAccountPerMinute(int loginAccountPerMinute) {
            this.loginAccountPerMinute = loginAccountPerMinute;
        }
    }
}
