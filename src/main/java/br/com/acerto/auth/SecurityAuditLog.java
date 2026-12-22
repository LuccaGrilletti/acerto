package br.com.acerto.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

/**
 * The security events worth keeping, in one logger ({@code acerto.security}) so they can be kept or
 * sent apart from the rest: logins, failed or not, and changes to credentials. Users and clients go
 * by id. Never written: an e-mail that was typed (it may be a stranger's, or a password typed in the
 * wrong field), a password or a token.
 */
@Component
public class SecurityAuditLog {

    private static final Logger log = LoggerFactory.getLogger("acerto.security");

    @EventListener
    void loginSucceeded(AuthenticationSuccessEvent event) {
        Authentication authentication = event.getAuthentication();
        if (authentication.getPrincipal() instanceof AuthenticatedUser user) {
            log.info("Login succeeded: user {} ({}) from {}", user.userId(), user.role(), addressOf(authentication));
        }
    }

    @EventListener
    void loginFailed(AbstractAuthenticationFailureEvent event) {
        log.info("Login failed ({}) from {}", event.getException().getClass().getSimpleName(),
                addressOf(event.getAuthentication()));
    }

    void passwordChanged(UUID userId, String address) {
        afterCommit(() -> log.info("Password changed: user {} from {}", userId, address));
    }

    void accessLinkIssued(UUID clientId) {
        String issuer = currentUser();
        afterCommit(() -> log.info("Access link issued: client {} by user {}", clientId, issuer));
    }

    void accessLinkUsed(UUID clientId, boolean passwordReset) {
        afterCommit(() -> log.info("Access link used: client {}, {}", clientId,
                passwordReset ? "password reset" : "login created"));
    }

    /** Changes are logged once committed, so a rolled-back one never shows as done. */
    private static void afterCommit(Runnable entry) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            entry.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                entry.run();
            }
        });
    }

    private static String addressOf(Authentication authentication) {
        return authentication.getDetails() instanceof WebAuthenticationDetails details
                ? details.getRemoteAddress()
                : "unknown";
    }

    private static String currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user
                ? user.userId().toString()
                : "unknown";
    }
}
