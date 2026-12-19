package br.com.acerto.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CredentialsTest {

    @Test
    @DisplayName("Trims and lower-cases the e-mail")
    void normalizesEmail() {
        assertEquals("jane.doe@example.com", Credentials.normalizeEmail("  Jane.Doe@Example.COM "));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "jane", "@example.com", "jane@", "jane@@example.com", "ja ne@example.com"})
    @DisplayName("Rejects a missing or malformed e-mail")
    void rejectsInvalidEmail(String email) {
        assertThrows(IllegalArgumentException.class, () -> Credentials.normalizeEmail(email));
    }

    @Test
    @DisplayName("Rejects an e-mail longer than the column")
    void rejectsLongEmail() {
        String email = "a".repeat(Credentials.EMAIL_MAX_LENGTH) + "@example.com";

        assertThrows(IllegalArgumentException.class, () -> Credentials.normalizeEmail(email));
    }

    @Test
    @DisplayName("Accepts a password of exactly the minimum length, with no composition rules")
    void acceptsMinimumPassword() {
        assertDoesNotThrow(() -> Credentials.checkPassword("abcdefgh"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"abcdefg", "1234567"})
    @DisplayName("Rejects a password shorter than the minimum")
    void rejectsShortPassword(String password) {
        assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword(password));
    }

    @Test
    @DisplayName("Counts characters, not UTF-16 units, toward the minimum")
    void countsCodePoints() {
        // Four emoji are eight UTF-16 units but only four characters.
        assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword("😀😀😀😀"));
    }

    @Test
    @DisplayName("Rejects a password over the 72 bytes BCrypt reads, instead of truncating it")
    void rejectsPasswordOverBcryptLimit() {
        assertDoesNotThrow(() -> Credentials.checkPassword("a".repeat(72)));
        assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword("a".repeat(73)));
        // 37 characters of two bytes each: under 72 characters but over 72 bytes.
        assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword("é".repeat(37)));
    }

    @Test
    @DisplayName("Never puts the password in the error message")
    void doesNotLeakPassword() {
        WeakPasswordException e = assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword("secret"));

        assertFalse(e.getMessage().contains("secret"));
    }
}
