package com.earhickenbick.saas.core.security;

import com.earhickenbick.saas.core.exception.SaasExceptions.ValidationDomainException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public final class PasswordPolicy {

    private static final int MIN_LENGTH = 8;
    private static final int MAX_BCRYPT_BYTES = 72;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final BCryptPasswordEncoder encoder;
    private final String dummyHash;

    public PasswordPolicy(int bcryptStrength) {
        this.encoder = new BCryptPasswordEncoder(bcryptStrength);
        this.dummyHash = encoder.encode("dummy-timing-guard-password-0000");
    }

    public PasswordPolicy() {
        this(10);
    }

    public String hashPassword(String rawPassword) {
        validatePassword(rawPassword);
        return encoder.encode(rawPassword);
    }

    public boolean matches(String rawPassword, String encodedHash) {
        if (rawPassword == null || encodedHash == null) {
            encoder.matches("invalid", dummyHash);
            return false;
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES) {
            encoder.matches("invalid", dummyHash);
            return false;
        }
        return encoder.matches(rawPassword, encodedHash);
    }

    public void simulateHashComparison() {
        encoder.matches("invalid-credential-timing", dummyHash);
    }

    public static void validatePassword(String rawPassword) {
        if (rawPassword == null || rawPassword.length() < MIN_LENGTH) {
            throw new ValidationDomainException("Password must be at least " + MIN_LENGTH + " characters");
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES) {
            throw new ValidationDomainException("Password must not exceed " + MAX_BCRYPT_BYTES + " UTF-8 bytes");
        }
    }

    public static String generateOpaqueToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
