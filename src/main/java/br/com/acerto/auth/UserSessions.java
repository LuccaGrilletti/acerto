package br.com.acerto.auth;

import br.com.acerto.client.ClientDeactivated;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

/**
 * Ends the open sessions of a user (ADR-0010): when their client is deactivated and after a
 * password reset. Expired sessions are logged out on their next request. The registry is in
 * memory, which fits the single instance of ADR-0003.
 */
@Component
@RequiredArgsConstructor
class UserSessions {

    private final SessionRegistry registry;
    private final UserAccountRepository users;

    /** Runs after the deactivation commits, so a rolled-back deactivation keeps the sessions. */
    @TransactionalEventListener
    void onClientDeactivated(ClientDeactivated event) {
        users.findByClientId(event.clientId()).ifPresent(user -> expireAll(user.getId()));
    }

    void expireAll(UUID userId) {
        registry.getAllPrincipals().stream()
                .filter(principal -> principal instanceof AuthenticatedUser user && user.userId().equals(userId))
                .flatMap(principal -> registry.getAllSessions(principal, false).stream())
                .forEach(SessionInformation::expireNow);
    }
}
