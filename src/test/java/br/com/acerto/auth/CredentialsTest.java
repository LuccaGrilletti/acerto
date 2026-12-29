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
import static org.junit.jupiter.api.Assertions.assertTrue;

class CredentialsTest {

    private static final String EMAIL = "jane.doe@example.com";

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
    @DisplayName("Accepts an e-mail of 128 characters, the most Mercado Pago takes, and rejects a longer one")
    void rejectsLongEmail() {
        String longest = "a".repeat(116) + "@example.com";

        assertEquals(128, longest.length());
        assertEquals(longest, Credentials.normalizeEmail(" " + longest + " "));
        assertThrows(IllegalArgumentException.class, () -> Credentials.normalizeEmail("a" + longest));
    }

    @Test
    @DisplayName("Accepts a password of exactly the minimum length, with no composition rules")
    void acceptsMinimumPassword() {
        assertDoesNotThrow(() -> Credentials.checkPassword("tijolo azu", EMAIL));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"tijolo az", "123456789"})
    @DisplayName("Rejects a password shorter than the minimum")
    void rejectsShortPassword(String password) {
        assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword(password, EMAIL));
    }

    @Test
    @DisplayName("Counts characters, not UTF-16 units, toward the minimum")
    void countsCodePoints() {
        // Five emoji are ten UTF-16 units but only five characters.
        assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword("😀😀😀😀😀", EMAIL));
    }

    @Test
    @DisplayName("Rejects a password over the 72 bytes BCrypt reads, instead of truncating it")
    void rejectsPasswordOverBcryptLimit() {
        assertDoesNotThrow(() -> Credentials.checkPassword("a".repeat(72), EMAIL));
        assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword("a".repeat(73), EMAIL));
        // 37 characters of two bytes each: under 72 characters but over 72 bytes.
        assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword("é".repeat(37), EMAIL));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1234567890", "qwertyuiop", "QwertyUiop", "minhasenha"})
    @DisplayName("Rejects passwords from the list of common ones, in any letter case")
    void rejectsCommonPassword(String password) {
        WeakPasswordException e = assertThrows(WeakPasswordException.class,
                () -> Credentials.checkPassword(password, EMAIL));

        assertTrue(e.getMessage().contains("muito comum"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"acerto2026", "Marmita@123", "jane.doe@example.com", "JaneDoe2026", "2026-jane-doe"})
    @DisplayName("Rejects the login or the name of the service dressed up with digits and symbols")
    void rejectsContextPassword(String password) {
        assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword(password, EMAIL));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Senha@2026", "Brasil#2026", "flamengo1981", "Família@2026", "São Paulo 10", "2026Corinthians!"})
    @DisplayName("Rejects an obvious Brazilian word dressed up with digits and symbols, with or without accents")
    void rejectsObviousWord(String password) {
        WeakPasswordException e = assertThrows(WeakPasswordException.class,
                () -> Credentials.checkPassword(password, EMAIL));

        assertTrue(e.getMessage().contains("palavra óbvia"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"acerto de contas", "senha do portão", "brasil janela verde", "jane doe e o gato", "1234567890 tijolos"})
    @DisplayName("Compares the whole password: a longer one may contain a common one or the login")
    void acceptsPasswordContainingGuessableParts(String password) {
        assertDoesNotThrow(() -> Credentials.checkPassword(password, EMAIL));
    }

    @Test
    @DisplayName("Checks the password even when the e-mail is missing or malformed")
    void toleratesBadEmail() {
        assertDoesNotThrow(() -> Credentials.checkPassword("tijolo azul", null));
        assertDoesNotThrow(() -> Credentials.checkPassword("tijolo azul", "@"));
        assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword("acerto2026", null));
    }

    @Test
    @DisplayName("Never puts the password in the error message")
    void doesNotLeakPassword() {
        WeakPasswordException e = assertThrows(WeakPasswordException.class, () -> Credentials.checkPassword("secret", EMAIL));

        assertFalse(e.getMessage().contains("secret"));
    }
}
