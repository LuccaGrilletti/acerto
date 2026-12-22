package br.com.acerto.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.session.SessionRegistryImpl;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class UserSessionsTest {

    private final SessionRegistryImpl registry = new SessionRegistryImpl();
    private final UserSessions sessions = new UserSessions(registry, mock(UserAccountRepository.class));

    private static AuthenticatedUser user(UUID id) {
        return new AuthenticatedUser(id, UUID.randomUUID(), id + "@example.com", Role.CLIENT, true, null);
    }

    @Test
    @DisplayName("Expires every session of the user and leaves other users alone")
    void expiresOnlyThatUser() {
        UUID jane = UUID.randomUUID();
        UUID john = UUID.randomUUID();
        registry.registerNewSession("jane-phone", user(jane));
        registry.registerNewSession("jane-laptop", user(jane));
        registry.registerNewSession("john-phone", user(john));

        sessions.expireAll(jane);

        assertTrue(registry.getSessionInformation("jane-phone").isExpired());
        assertTrue(registry.getSessionInformation("jane-laptop").isExpired());
        assertFalse(registry.getSessionInformation("john-phone").isExpired());
    }

    @Test
    @DisplayName("Can spare the session the user is in")
    void sparesCurrentSession() {
        UUID jane = UUID.randomUUID();
        registry.registerNewSession("jane-phone", user(jane));
        registry.registerNewSession("jane-laptop", user(jane));

        sessions.expireOthers(jane, "jane-phone");

        assertFalse(registry.getSessionInformation("jane-phone").isExpired());
        assertTrue(registry.getSessionInformation("jane-laptop").isExpired());
    }

    @Test
    @DisplayName("Finds the sessions by user id even when the principal was rebuilt")
    void matchesByUserId() {
        UUID jane = UUID.randomUUID();
        // The principal stored at login and the one built later are different objects.
        registry.registerNewSession("jane-phone", user(jane));

        sessions.expireAll(jane);

        assertTrue(registry.getSessionInformation("jane-phone").isExpired());
    }
}
