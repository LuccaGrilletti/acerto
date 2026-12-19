package br.com.acerto.clientarea;

import br.com.acerto.account.ClientAccount;
import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.client.ClientNotFoundException;
import br.com.acerto.client.ClientRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Reads for the customer area. Every method takes the logged-in user and derives the client from
 * it, never from the request, so a customer only ever sees their own data (ADR-0010).
 */
@Service
@RequiredArgsConstructor
public class ClientAreaService {

    private final ClientRepository clients;
    private final ClientAccount account;

    @PreAuthorize("hasRole('CLIENT')")
    @Transactional(readOnly = true)
    public ClientHome home(AuthenticatedUser user) {
        UUID clientId = user.requireClientId();
        String name = clients.findById(clientId).orElseThrow(() -> new ClientNotFoundException(clientId)).getName();
        return new ClientHome(name, account.balance(clientId));
    }

    /** The customer's own statement, with labels instead of the admin's reasons. */
    @PreAuthorize("hasRole('CLIENT')")
    @Transactional(readOnly = true)
    public ClientStatement statement(AuthenticatedUser user) {
        return ClientStatement.of(account.statement(user.requireClientId()));
    }
}
