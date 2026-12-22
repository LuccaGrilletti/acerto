package br.com.acerto.auth;

import br.com.acerto.client.Client;
import br.com.acerto.client.ClientNotFoundException;
import br.com.acerto.client.ClientRepository;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Issues and redeems access links (ADR-0010). The admin issues one per client; whoever opens it
 * chooses the login e-mail and password, or only a new password when the client already has a
 * user. Issuing is for admins; redeeming is public, since the link itself is the credential.
 */
@Service
@EnableConfigurationProperties(AccessLinkService.Properties.class)
@RequiredArgsConstructor
public class AccessLinkService {

    private static final String EMAIL_CONSTRAINT = "uq_users_email";

    private final AccessLinkRepository links;
    private final UserAccountRepository users;
    private final ClientRepository clients;
    private final PasswordEncoder passwordEncoder;
    private final UserSessions sessions;
    private final LoginThrottle loginThrottle;
    private final SecurityAuditLog auditLog;
    private final Properties properties;
    private final Clock clock;

    @ConfigurationProperties("acerto.access-link")
    record Properties(@DefaultValue("48h") Duration validity) {
    }

    /** A link just issued. The raw token exists only here, to be shown once to the admin. */
    public record IssuedLink(String token, LocalDateTime expiresAt, boolean passwordReset) {
    }

    /** What the page of an open link needs: who it is for and, on a reset, the current login. */
    public record LinkDetails(String clientName, Optional<String> currentEmail) {

        public boolean passwordReset() {
            return currentEmail.isPresent();
        }
    }

    /** Issues a new link for an active client and revokes the ones still open. */
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public IssuedLink issue(UUID clientId) {
        // Serializes issuing per client, so two admins cannot leave two open links.
        Client client = clients.lockById(clientId).orElseThrow(() -> new ClientNotFoundException(clientId));
        if (!client.isActive()) {
            throw new InactiveClientException(clientId);
        }
        LocalDateTime now = now();
        links.findUnclosedByClientId(clientId).forEach(link -> link.revoke(now));
        String token = AccessTokens.generate();
        AccessLink link = links.save(AccessLink.issue(clientId, AccessTokens.hash(token), now, properties.validity()));
        auditLog.accessLinkIssued(clientId);
        return new IssuedLink(token, link.getExpiresAt(), users.findByClientId(clientId).isPresent());
    }

    /** The details of an open link, or empty when it cannot be used, whatever the reason. */
    @Transactional(readOnly = true)
    public Optional<LinkDetails> inspect(String token) {
        LocalDateTime now = now();
        return links.findByTokenHash(AccessTokens.hash(token))
                .filter(link -> link.isOpen(now))
                .flatMap(link -> clients.findById(link.getClientId()))
                .filter(Client::isActive)
                .map(client -> new LinkDetails(client.getName(),
                        users.findByClientId(client.getId()).map(UserAccount::getEmail)));
    }

    /**
     * Uses the link: creates the client's user with {@code email} and the password, or, when the
     * client already has a user, only sets the new password ({@code email} is ignored) and ends
     * that user's other sessions. A reset also lifts the login limits of that e-mail (ADR-0015).
     */
    @Transactional
    public void redeem(String token, String email, String rawPassword) {
        LocalDateTime now = now();
        AccessLink link = links.lockByTokenHash(AccessTokens.hash(token))
                .filter(candidate -> candidate.isOpen(now))
                .orElseThrow(InvalidAccessLinkException::new);
        Client client = clients.findById(link.getClientId())
                .filter(Client::isActive)
                .orElseThrow(InvalidAccessLinkException::new);
        Optional<UserAccount> existing = users.findByClientId(client.getId());
        Credentials.checkPassword(rawPassword, existing.map(UserAccount::getEmail).orElse(email));
        String passwordHash = passwordEncoder.encode(rawPassword);

        if (existing.isPresent()) {
            existing.get().changePassword(passwordHash);
            sessions.expireAll(existing.get().getId());
            loginThrottle.forgetEmail(existing.get().getEmail());
        } else {
            createUser(client.getId(), email, passwordHash);
        }
        link.use(now);
        auditLog.accessLinkUsed(client.getId(), existing.isPresent());
    }

    private void createUser(UUID clientId, String email, String passwordHash) {
        String normalized = Credentials.normalizeEmail(email);
        if (users.findByEmail(normalized).isPresent()) {
            throw new DuplicateEmailException(normalized);
        }
        try {
            users.saveAndFlush(UserAccount.forClient(clientId, normalized, passwordHash));
        } catch (DataIntegrityViolationException e) {
            // Someone took the e-mail between the check and the insert.
            if (e.getCause() instanceof ConstraintViolationException cve
                    && EMAIL_CONSTRAINT.equals(cve.getConstraintName())) {
                throw new DuplicateEmailException(normalized);
            }
            throw e;
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
