package br.com.acerto.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lets a logged-in user, admin or customer, change their own password (ADR-0015). The current
 * password is asked again and counts toward the login limits, so an unlocked phone or a stolen
 * session is not enough to take the account over, nor a way around the limits to guess it.
 */
@Service
@RequiredArgsConstructor
public class PasswordChangeService {

    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;
    private final LoginThrottle loginThrottle;
    private final UserSessions sessions;
    private final SecurityAuditLog auditLog;

    /** Where a change is asked from: the address, for the limits, and the session, which stays open. */
    public record Origin(String address, String sessionId) {
    }

    /**
     * Changes the password and ends the user's other sessions.
     *
     * @throws WeakPasswordException         if the new password breaks the policy or is the current one
     * @throws WrongPasswordException        if {@code currentPassword} is wrong
     * @throws TooManyLoginAttemptsException if too many wrong passwords were given
     */
    @PreAuthorize("isAuthenticated()")
    @Transactional
    public void change(AuthenticatedUser user, String currentPassword, String newPassword, Origin origin) {
        UserAccount account = users.findById(user.userId())
                .orElseThrow(() -> new IllegalStateException("User " + user.userId() + " no longer exists"));
        Credentials.checkPassword(newPassword, account.getEmail());

        LoginThrottle.Attempt attempt = loginThrottle.start(account.getEmail(), origin.address());
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, account.passwordHash())) {
            throw new WrongPasswordException();
        }
        attempt.succeeded();
        // Only said to someone who proved to know the current password.
        if (currentPassword.equals(newPassword)) {
            throw new WeakPasswordException("A nova senha deve ser diferente da atual");
        }
        account.changePassword(passwordEncoder.encode(newPassword));
        sessions.expireOthers(account.getId(), origin.sessionId());
        auditLog.passwordChanged(account.getId(), origin.address());
    }
}
