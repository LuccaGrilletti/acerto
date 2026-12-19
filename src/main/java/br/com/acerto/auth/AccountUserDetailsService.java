package br.com.acerto.auth;

import br.com.acerto.client.Client;
import br.com.acerto.client.ClientRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads users for form login by e-mail. A client user is disabled while the client is
 * deactivated (ADR-0010), so deactivating a client is enough to block the login.
 */
@Service
@RequiredArgsConstructor
class AccountUserDetailsService implements UserDetailsService {

    private final UserAccountRepository users;
    private final ClientRepository clients;

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String email) {
        String normalized;
        try {
            normalized = Credentials.normalizeEmail(email);
        } catch (IllegalArgumentException e) {
            throw new UsernameNotFoundException("Unknown user");
        }
        UserAccount user = users.findByEmail(normalized)
                .orElseThrow(() -> new UsernameNotFoundException("Unknown user"));
        boolean enabled = user.clientId()
                .map(clientId -> clients.findById(clientId).map(Client::isActive).orElse(false))
                .orElse(true);
        return AuthenticatedUser.of(user, enabled);
    }
}
