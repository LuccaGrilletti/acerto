package br.com.acerto.auth;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Rules for logins and passwords (ADR-0010), in one place so the entity, the forms and the
 * bootstrap agree. Passwords follow NIST SP 800-63B: a minimum length and no composition rules.
 */
public final class Credentials {

    public static final int EMAIL_MAX_LENGTH = 254;
    public static final int PASSWORD_MIN_LENGTH = 8;
    /** BCrypt only reads the first 72 bytes; longer passwords are refused instead of truncated. */
    public static final int PASSWORD_MAX_BYTES = 72;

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

    /** Fails if the raw password breaks the policy. Never includes the password in the message. */
    public static void checkPassword(String rawPassword) {
        if (rawPassword == null || rawPassword.codePointCount(0, rawPassword.length()) < PASSWORD_MIN_LENGTH) {
            throw new WeakPasswordException("A senha deve ter pelo menos " + PASSWORD_MIN_LENGTH + " caracteres");
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > PASSWORD_MAX_BYTES) {
            throw new WeakPasswordException("A senha é longa demais");
        }
    }
}
