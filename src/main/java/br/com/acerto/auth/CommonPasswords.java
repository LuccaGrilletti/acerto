package br.com.acerto.auth;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Passwords attackers try first (ADR-0015), from a public list shipped with the application, so no
 * password is ever sent to a third party to be checked. The whole password is compared, ignoring
 * letter case. That list is international, so a short list of ours adds the words Brazilians, and
 * this business, would use with digits and symbols around them.
 */
final class CommonPasswords {

    private static final Set<String> PASSWORDS = load("/security/common-passwords.txt");
    /** Lower case, letters only and without accents, as {@link Credentials} compares them. */
    private static final Set<String> WORDS = load("/security/common-words.txt");

    private CommonPasswords() {
    }

    static boolean contains(String rawPassword) {
        return PASSWORDS.contains(rawPassword.toLowerCase(Locale.ROOT));
    }

    static boolean isCommonWord(String letters) {
        return WORDS.contains(letters);
    }

    private static Set<String> load(String resource) {
        try (InputStream in = CommonPasswords.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing " + resource);
            }
            return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines()
                    .collect(Collectors.toUnmodifiableSet());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
