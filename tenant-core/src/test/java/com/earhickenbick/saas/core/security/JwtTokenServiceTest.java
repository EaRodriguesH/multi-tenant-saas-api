package com.earhickenbick.saas.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.earhickenbick.saas.core.exception.SaasExceptions.InvalidTokenException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JwtTokenServiceTest {

    private static final byte[] VALID_SECRET = "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8);

    @Test
    void shouldIssueAndVerifyValidToken() {
        Instant fixed = Instant.parse("2026-12-03T12:00:00Z");
        JwtTokenService service = new JwtTokenService(VALID_SECRET, "multi-tenant-saas", Duration.ofHours(1), Clock.fixed(fixed, ZoneOffset.UTC));
        TenantPrincipal expected = new TenantPrincipal(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "acme",
                "owner@acme.test",
                TenantRole.OWNER
        );

        String token = service.issueToken(expected);
        TenantPrincipal actual = service.verify(token);

        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void shouldRejectShortOrLowEntropySecrets() {
        assertThatThrownBy(() -> new JwtTokenService("short".getBytes(StandardCharsets.UTF_8), "iss", Duration.ofMinutes(5), Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("32 bytes");

        byte[] repeated = new byte[32];
        assertThatThrownBy(() -> new JwtTokenService(repeated, "iss", Duration.ofMinutes(5), Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("entropy");
    }

    @Test
    void shouldRejectExpiredToken() {
        Instant issuedAt = Instant.parse("2026-12-03T12:00:00Z");
        JwtTokenService issuer = new JwtTokenService(VALID_SECRET, "multi-tenant-saas", Duration.ofSeconds(60), Clock.fixed(issuedAt, ZoneOffset.UTC));
        JwtTokenService verifierLater = new JwtTokenService(VALID_SECRET, "multi-tenant-saas", Duration.ofSeconds(60), Clock.fixed(issuedAt.plusSeconds(61), ZoneOffset.UTC));

        String token = issuer.issueToken(new TenantPrincipal(UUID.randomUUID(), UUID.randomUUID(), "acme", "u@acme.test", TenantRole.MEMBER));

        assertThatThrownBy(() -> verifierLater.verify(token))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void shouldRejectTamperedPayloadOrSignature() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-03T12:00:00Z"), ZoneOffset.UTC);
        JwtTokenService service = new JwtTokenService(VALID_SECRET, "multi-tenant-saas", Duration.ofHours(1), clock);
        String token = service.issueToken(new TenantPrincipal(UUID.randomUUID(), UUID.randomUUID(), "acme", "m@acme.test", TenantRole.MEMBER));

        String[] parts = token.split("\\.");
        String payloadJson = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String escalatedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payloadJson.replace("MEMBER", "OWNER").getBytes(StandardCharsets.UTF_8));
        String tampered = parts[0] + "." + escalatedPayload + "." + parts[2];

        assertThatThrownBy(() -> service.verify(tampered))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("signature");
    }

    @Test
    void shouldRejectTokenWithWrongIssuer() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-03T12:00:00Z"), ZoneOffset.UTC);
        JwtTokenService otherIssuer = new JwtTokenService(VALID_SECRET, "other-app", Duration.ofHours(1), clock);
        JwtTokenService verifier = new JwtTokenService(VALID_SECRET, "multi-tenant-saas", Duration.ofHours(1), clock);

        String token = otherIssuer.issueToken(new TenantPrincipal(UUID.randomUUID(), UUID.randomUUID(), "acme", "m@acme.test", TenantRole.ADMIN));

        assertThatThrownBy(() -> verifier.verify(token))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("issuer");
    }
}
