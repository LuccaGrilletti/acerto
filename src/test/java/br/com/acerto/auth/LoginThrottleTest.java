package br.com.acerto.auth;

import br.com.acerto.MutableClock;
import br.com.acerto.auth.FailureCounter.Limit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Limits here: 2 per e-mail and network, 4 per network, 5 per e-mail. */
class LoginThrottleTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 22, 12, 0);
    private static final String JANE = "jane@example.com";
    private static final String HOME = "203.0.113.1";
    private static final String ELSEWHERE = "203.0.113.2";

    private final MutableClock clock = new MutableClock(START, ZoneOffset.UTC);
    private final LoginThrottle throttle = new LoginThrottle(new LoginThrottle.Properties(
            new Limit(2, Duration.ofMinutes(15)),
            new Limit(4, Duration.ofMinutes(15)),
            new Limit(5, Duration.ofHours(1))), clock);

    private void fail(String email, String address, int times) {
        for (int i = 0; i < times; i++) {
            throttle.start(email, address);
        }
    }

    private void assertRefused(String email, String address) {
        assertThrows(TooManyLoginAttemptsException.class, () -> throttle.start(email, address));
    }

    private void assertAllowed(String email, String address) {
        assertDoesNotThrow(() -> throttle.start(email, address).cancel());
    }

    @Test
    @DisplayName("Failures on one network do not lock the owner out on another")
    void ownerIsNotLockedOut() {
        fail(JANE, HOME, 2);

        assertRefused(JANE, HOME);
        assertAllowed(JANE, ELSEWHERE);
        assertAllowed("john@example.com", HOME);
    }

    @Test
    @DisplayName("Letter case and spaces do not make another e-mail")
    void normalizesEmail() {
        fail(JANE, HOME, 2);

        assertRefused(" Jane@Example.com ", HOME);
    }

    @Test
    @DisplayName("One network trying many accounts is refused, whatever the e-mail")
    void limitsNetwork() {
        for (int i = 0; i < 4; i++) {
            fail("user" + i + "@example.com", HOME, 1);
        }

        assertRefused(JANE, HOME);
        assertAllowed(JANE, ELSEWHERE);
    }

    @Test
    @DisplayName("Malformed e-mails count for the network")
    void malformedEmailCounts() {
        fail("not an e-mail", HOME, 4);

        assertRefused("not an e-mail", HOME);
        assertRefused(JANE, HOME);
    }

    @Test
    @DisplayName("One account tried from many networks is refused everywhere until the window ends")
    void limitsEmail() {
        for (int i = 0; i < 5; i++) {
            fail(JANE, "198.51.100." + i, 1);
        }

        assertRefused(JANE, HOME);
        clock.set(START.plusHours(1));
        assertAllowed(JANE, HOME);
    }

    @Test
    @DisplayName("A success clears that e-mail on that network")
    void successClearsPair() {
        fail(JANE, HOME, 1);
        throttle.start(JANE, HOME).succeeded();

        fail(JANE, HOME, 2);
        assertRefused(JANE, HOME);
    }

    @Test
    @DisplayName("A success does not clear the network's failures, so an own account resets nothing")
    void successKeepsNetworkCount() {
        for (int i = 0; i < 3; i++) {
            fail("user" + i + "@example.com", HOME, 1);
            throttle.start("attacker@example.com", HOME).succeeded();
        }
        fail("user3@example.com", HOME, 1);

        assertRefused(JANE, HOME);
    }

    @Test
    @DisplayName("Attempts refused by one limit do not use up the others")
    void refusalCountsNothing() {
        fail(JANE, HOME, 2);
        for (int i = 0; i < 10; i++) {
            assertRefused(JANE, HOME);
        }

        // Two of four on the network and two of five on the e-mail are still the only ones counted.
        fail("john@example.com", HOME, 2);
        fail(JANE, ELSEWHERE, 2);
        fail(JANE, "203.0.113.3", 1);
        assertRefused(JANE, "203.0.113.4");
    }

    @Test
    @DisplayName("A cancelled attempt does not count")
    void cancelledDoesNotCount() {
        for (int i = 0; i < 10; i++) {
            throttle.start(JANE, HOME).cancel();
        }

        assertAllowed(JANE, HOME);
    }

    @Test
    @DisplayName("Forgetting an e-mail frees it everywhere, and leaves the network's count")
    void forgetsEmail() {
        fail(JANE, HOME, 2);
        fail(JANE, ELSEWHERE, 2);
        fail(JANE, "203.0.113.3", 1);

        throttle.forgetEmail(JANE);

        fail(JANE, HOME, 2);
        assertRefused("john@example.com", HOME);
        assertAllowed(JANE, ELSEWHERE);
    }

    @Test
    @DisplayName("Every limit must be configured")
    void requiresLimits() {
        Limit limit = new Limit(1, Duration.ofMinutes(1));

        assertThrows(IllegalArgumentException.class, () -> new LoginThrottle.Properties(limit, null, limit));
    }
}
