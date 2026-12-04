package com.campuswatch.framework.common.security;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Salted PBKDF2-HMAC-SHA256 password hashing utility for mock account credentials.
 * Format: {@code $pbkdf2-sha256$<iterations>$<saltHex>$<hashHex>}.
 */
public final class PasswordHasher {

    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String PREFIX = "$pbkdf2-sha256$";
    private static final int DEFAULT_ITERATIONS = 10_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_LENGTH_BITS = 256;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();

    private PasswordHasher() {}

    public static String hash(String rawPassword) {
        if (rawPassword == null || rawPassword.isEmpty()) {
            throw new IllegalArgumentException("Password must not be empty");
        }
        byte[] salt = new byte[SALT_BYTES];
        SECURE_RANDOM.nextBytes(salt);
        return hashWithSalt(rawPassword, salt, DEFAULT_ITERATIONS);
    }

    public static String hashWithSalt(String rawPassword, byte[] salt, int iterations) {
        byte[] derived = deriveKey(rawPassword, salt, iterations);
        return PREFIX + iterations + "$" + HEX.formatHex(salt) + "$" + HEX.formatHex(derived);
    }

    public static boolean matches(String rawPassword, String encodedHash) {
        if (rawPassword == null || encodedHash == null || !encodedHash.startsWith(PREFIX)) {
            return false;
        }
        String rest = encodedHash.substring(PREFIX.length());
        String[] parts = rest.split("\\$");
        if (parts.length != 3) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[0]);
            if (iterations <= 0) {
                return false;
            }
            byte[] salt = HEX.parseHex(parts[1]);
            byte[] expected = HEX.parseHex(parts[2]);
            byte[] actual = deriveKey(rawPassword, salt, iterations);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static byte[] deriveKey(String rawPassword, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(rawPassword.toCharArray(), salt, iterations, KEY_LENGTH_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(ALGORITHM);
            return factory.generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 unavailable", ex);
        } finally {
            spec.clearPassword();
        }
    }
}
