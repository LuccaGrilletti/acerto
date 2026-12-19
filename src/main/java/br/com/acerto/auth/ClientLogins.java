package br.com.acerto.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Which clients can log in, and with which e-mail, for the admin's client list. */
@Service
@RequiredArgsConstructor
public class ClientLogins {

    private final UserAccountRepository users;

    /** Login e-mail by client id; clients without a user are absent. */
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public Map<UUID, String> emailsByClient(Collection<UUID> clientIds) {
        if (clientIds.isEmpty()) {
            return Map.of();
        }
        return users.findByClientIds(clientIds).stream()
                .collect(Collectors.toMap(user -> user.clientId().orElseThrow(), UserAccount::getEmail));
    }
}
