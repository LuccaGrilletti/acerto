package br.com.acerto.auth;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * Rules for logins and passwords (ADR-0010, ADR-0015), in one place so the entity, the forms and
 * the bootstrap agree. Passwords have a minimum length and may not be easy to guess; there are no
 * composition rules, as NIST SP 800-63B asks.
 */
public final class Credentials {

    public static final int EMAIL_MAX_LENGTH = 254;
    public static final int PASSWORD_MIN_LENGTH = 10;
    /** BCrypt only reads the first 72 bytes; longer passwords are refused instead of truncated. */
    public static final int PASSWORD_MAX_BYTES = 72;

    /** Words anyone attacking this application would try, with digits around them. */
    private static final Set<String> SERVICE_WORDS = Set.of("acerto", "marmita", "marmitas");

    private Credentials() {
    }

    /** Trims and lower-cases the e-mail, the form used to store it and to look it up. */
    public static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("E-mail is required");
        }
        String normalized = email.strip().toLowerCase(Locale.ROOT);
        int at = normalized.indexOf('@');
        if (at <= 0 || at != normalized.lastIndexOf('@') || at == normalized.length() - 1
                || normalized.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("E-mail is invalid");
        }
        if (normalized.length() > EMAIL_MAX_LENGTH) {
            throw new IllegalArgumentException("E-mail is too long");
        }
        return normalized;
    }

    /**
     * Fails if the raw password breaks the policy for the user with this e-mail, which may still be
     * missing or malformed. Never includes the password in the message.
     */
    public static void checkPassword(String rawPassword, String email) {
        if (rawPassword == null || rawPassword.codePointCount(0, rawPassword.length()) < PASSWORD_MIN_LENGTH) {
            throw new WeakPasswordException("A senha deve ter pelo menos " + PASSWORD_MIN_LENGTH + " caracteres");
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > PASSWORD_MAX_BYTES) {
            throw new WeakPasswordException("A senha é longa demais");
        }
        if (CommonPasswords.contains(rawPassword)) {
            throw new WeakPasswordException("Essa senha é muito comum e fácil de adivinhar. Escolha outra");
        }
        if (isGuessableFromContext(rawPassword, email)) {
            throw new WeakPasswordException("A senha não pode ser só o seu e-mail ou o nome do Acerto com números");
        }
    }

    /** Whether, digits and symbols aside, all that is left is the login or a word of the business. */
    private static boolean isGuessableFromContext(String rawPassword, String email) {
        String letters = lettersOf(rawPassword);
        if (letters.isEmpty()) {
            return false;
        }
        if (SERVICE_WORDS.contains(letters)) {
            return true;
        }
        return email != null
                && (letters.equals(lettersOf(email)) || letters.equals(lettersOf(email.split("@", 2)[0])));
    }

    private static String lettersOf(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("\\P{L}", "");
    }
}
