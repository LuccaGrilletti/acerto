package br.com.acerto.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccessTokensTest {

    @Test
    @DisplayName("Generates 256-bit URL-safe tokens that do not repeat")
    void generatesUrlSafeTokens() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String token = AccessTokens.generate();
            assertEquals(43, token.length(), "32 bytes in unpadded base64url");
            assertTrue(token.matches("[A-Za-z0-9_-]+"));
            tokens.add(token);
        }
        assertEquals(1000, tokens.size());
    }

    @Test
    @DisplayName("Hashes to 64 hex characters, always the same for the same token")
    void hashesDeterministically() {
        String token = AccessTokens.generate();

        String hash = AccessTokens.hash(token);

        assertTrue(hash.matches("[0-9a-f]{64}"));
        assertEquals(hash, AccessTokens.hash(token));
        assertNotEquals(hash, AccessTokens.hash(token + "x"));
        assertNotEquals(token, hash);
    }
}
