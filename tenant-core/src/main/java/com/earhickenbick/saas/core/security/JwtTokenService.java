package com.earhickenbick.saas.core.security;

import com.earhickenbick.saas.core.exception.SaasExceptions.InvalidTokenException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class JwtTokenService {

    private static final String HMAC_ALG = "HmacSHA256";
    private static final String HEADER_JSON = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final byte[] secretKey;
    private final String issuer;
    private final Duration accessTokenTtl;
    private final Clock clock;
    private final ObjectMapper objectMapper;
    private final String encodedHeader;

    public JwtTokenService(byte[] secretKey, String issuer, Duration accessTokenTtl, Clock clock) {
        validateSecret(secretKey);
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalArgumentException("JWT issuer must not be blank");
        }
        if (accessTokenTtl == null || accessTokenTtl.isZero() || accessTokenTtl.isNegative()) {
            throw new IllegalArgumentException("JWT TTL must be positive");
        }
        this.secretKey = secretKey.clone();
        this.issuer = issuer;
        this.accessTokenTtl = accessTokenTtl;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.objectMapper = new ObjectMapper();
        this.encodedHeader = base64UrlEncode(HEADER_JSON.getBytes(StandardCharsets.UTF_8));
    }

    public static void validateSecret(byte[] secretBytes) {
        if (secretBytes == null || secretBytes.length < 32) {
            throw new IllegalArgumentException("JWT secret must be at least 32 bytes");
        }
        Set<Byte> distinct = new HashSet<>();
        for (byte b : secretBytes) {
            distinct.add(b);
        }
        if (distinct.size() < 4) {
            throw new IllegalArgumentException("JWT secret has insufficient entropy (at least 4 distinct bytes required)");
        }
    }

    public String issueToken(TenantPrincipal principal) {
        Objects.requireNonNull(principal, "principal must not be null");
        Instant now = clock.instant();
        Instant exp = now.plus(accessTokenTtl);

        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", issuer);
        claims.put("sub", principal.userId().toString());
        claims.put("tid", principal.tenantId().toString());
        claims.put("tslug", principal.tenantSlug());
        claims.put("email", principal.email());
        claims.put("role", principal.role().name());
        claims.put("jti", UUID.randomUUID().toString());
        claims.put("iat", now.getEpochSecond());
        claims.put("exp", exp.getEpochSecond());

        try {
            byte[] payloadBytes = objectMapper.writeValueAsBytes(claims);
            String encodedPayload = base64UrlEncode(payloadBytes);
            String signingInput = encodedHeader + "." + encodedPayload;
            String signature = base64UrlEncode(hmacSha256(signingInput));
            return signingInput + "." + signature;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign JWT", ex);
        }
    }

    public TenantPrincipal verify(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidTokenException("Missing bearer token");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new InvalidTokenException("Malformed JWT");
        }

        String signingInput = parts[0] + "." + parts[1];
        byte[] expectedSig = hmacSha256(signingInput);
        byte[] providedSig = decodeBase64Url(parts[2], "signature");
        if (!MessageDigest.isEqual(expectedSig, providedSig)) {
            throw new InvalidTokenException("Invalid JWT signature");
        }

        Map<String, Object> header = parseJsonObject(parts[0], "header");
        if (!"HS256".equals(header.get("alg"))) {
            throw new InvalidTokenException("Unsupported JWT algorithm");
        }

        Map<String, Object> claims = parseJsonObject(parts[1], "payload");
        if (!issuer.equals(claims.get("iss"))) {
            throw new InvalidTokenException("Invalid JWT issuer");
        }

        long nowEpoch = clock.instant().getEpochSecond();
        long exp = readLongClaim(claims, "exp");
        if (nowEpoch >= exp) {
            throw new InvalidTokenException("JWT has expired");
        }

        UUID userId = readUuidClaim(claims, "sub");
        UUID tenantId = readUuidClaim(claims, "tid");
        String tenantSlug = readStringClaim(claims, "tslug");
        String email = readStringClaim(claims, "email");
        TenantRole role = readRoleClaim(claims, "role");

        return new TenantPrincipal(userId, tenantId, tenantSlug, email, role);
    }

    private Map<String, Object> parseJsonObject(String encoded, String partName) {
        try {
            byte[] decoded = decodeBase64Url(encoded, partName);
            return objectMapper.readValue(decoded, MAP_TYPE);
        } catch (InvalidTokenException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new InvalidTokenException("Invalid JWT " + partName);
        }
    }

    private byte[] decodeBase64Url(String input, String partName) {
        try {
            return Base64.getUrlDecoder().decode(input);
        } catch (IllegalArgumentException ex) {
            throw new InvalidTokenException("Invalid base64url in JWT " + partName);
        }
    }

    private byte[] hmacSha256(String signingInput) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(secretKey, HMAC_ALG));
            return mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", ex);
        }
    }

    private static String base64UrlEncode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static UUID readUuidClaim(Map<String, Object> claims, String key) {
        String raw = readStringClaim(claims, key);
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            throw new InvalidTokenException("Invalid UUID claim: " + key);
        }
    }

    private static String readStringClaim(Map<String, Object> claims, String key) {
        Object value = claims.get(key);
        if (!(value instanceof String str) || str.isBlank()) {
            throw new InvalidTokenException("Missing or invalid claim: " + key);
        }
        return str;
    }

    private static TenantRole readRoleClaim(Map<String, Object> claims, String key) {
        String raw = readStringClaim(claims, key);
        try {
            return TenantRole.valueOf(raw);
        } catch (IllegalArgumentException ex) {
            throw new InvalidTokenException("Unknown role claim: " + raw);
        }
    }

    private static long readLongClaim(Map<String, Object> claims, String key) {
        Object value = claims.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new InvalidTokenException("Missing numeric claim: " + key);
    }
}
