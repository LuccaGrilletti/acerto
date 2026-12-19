package br.com.acerto.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccessLinkTest {

    private static final UUID CLIENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 19, 10, 0);
    private static final Duration VALIDITY = Duration.ofHours(48);

    private static AccessLink link() {
        return AccessLink.issue(CLIENT_ID, "hash", NOW, VALIDITY);
    }

    @Test
    @DisplayName("A new link is open until it expires")
    void openUntilExpiry() {
        AccessLink link = link();

        assertEquals(NOW.plusHours(48), link.getExpiresAt());
        assertTrue(link.isOpen(NOW));
        assertTrue(link.isOpen(NOW.plusHours(48).minusSeconds(1)));
        assertFalse(link.isOpen(NOW.plusHours(48)));
    }

    @Test
    @DisplayName("A link works once")
    void singleUse() {
        AccessLink link = link();

        link.use(NOW.plusMinutes(5));

        assertEquals(NOW.plusMinutes(5), link.getUsedAt());
        assertFalse(link.isOpen(NOW.plusMinutes(6)));
        assertThrows(InvalidAccessLinkException.class, () -> link.use(NOW.plusMinutes(6)));
    }

    @Test
    @DisplayName("An expired link cannot be used")
    void expiredCannotBeUsed() {
        AccessLink link = link();

        assertThrows(InvalidAccessLinkException.class, () -> link.use(NOW.plusDays(3)));
        assertNull(link.getUsedAt());
    }

    @Test
    @DisplayName("A revoked link cannot be used, and revoking a used link changes nothing")
    void revocation() {
        AccessLink revoked = link();
        revoked.revoke(NOW.plusMinutes(1));
        assertFalse(revoked.isOpen(NOW.plusMinutes(2)));
        assertThrows(InvalidAccessLinkException.class, () -> revoked.use(NOW.plusMinutes(2)));

        AccessLink used = link();
        used.use(NOW.plusMinutes(1));
        used.revoke(NOW.plusMinutes(2));
        assertNull(used.getRevokedAt());
    }

    @Test
    @DisplayName("Requires a client, a token hash and a positive validity")
    void invariants() {
        assertThrows(IllegalArgumentException.class, () -> AccessLink.issue(null, "hash", NOW, VALIDITY));
        assertThrows(IllegalArgumentException.class, () -> AccessLink.issue(CLIENT_ID, " ", NOW, VALIDITY));
        assertThrows(IllegalArgumentException.class, () -> AccessLink.issue(CLIENT_ID, "hash", NOW, Duration.ZERO));
    }
}
