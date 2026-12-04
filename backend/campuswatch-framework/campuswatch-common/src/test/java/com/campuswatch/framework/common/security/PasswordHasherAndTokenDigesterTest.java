package com.campuswatch.framework.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class PasswordHasherAndTokenDigesterTest {

    @Test
    void passwordHasherHashesAndVerifiesWithConstantTimeCheck() {
        String encoded = PasswordHasher.hash("campuswatch-demo");
        assertThat(encoded).startsWith("$pbkdf2-sha256$");
        assertThat(PasswordHasher.matches("campuswatch-demo", encoded)).isTrue();
        assertThat(PasswordHasher.matches("wrong-password", encoded)).isFalse();
        assertThat(PasswordHasher.matches("campuswatch-demo", "invalid-format")).isFalse();
    }

    @Test
    void passwordHasherProducesDeterministicHashForKnownSalt() {
        byte[] salt = "0123456789abcdef".getBytes(StandardCharsets.UTF_8);
        String h1 = PasswordHasher.hashWithSalt("campuswatch-demo", salt, 10_000);
        String h2 = PasswordHasher.hashWithSalt("campuswatch-demo", salt, 10_000);
        assertThat(h1).isEqualTo(h2);
        assertThat(PasswordHasher.matches("campuswatch-demo", h1)).isTrue();
    }

    @Test
    void tokenDigesterGeneratesOpaqueTokenAndStableSha256Hex() {
        String token1 = TokenDigester.generateOpaqueToken();
        String token2 = TokenDigester.generateOpaqueToken();

        assertThat(token1).startsWith("cw_");
        assertThat(token1).isNotEqualTo(token2);
        String digest = TokenDigester.sha256Hex(token1);
        assertThat(digest).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(TokenDigester.sha256Hex(token1)).isEqualTo(digest);
    }
}
