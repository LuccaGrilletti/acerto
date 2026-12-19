package br.com.acerto.clientarea;

import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.account.ClientAccount;
import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.auth.Role;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientRepository;
import br.com.acerto.client.ClientService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The customer area and the ownership rules of method security (ADR-0010), with a real
 * {@link AuthenticatedUser} in the security context, as after a login.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ClientAreaServiceIntegrationTest {

    @Autowired
    private ClientAreaService service;

    @Autowired
    private ClientAccount account;

    @Autowired
    private ClientService clientService;

    @Autowired
    private ClientRepository clients;

    @Autowired
    private JdbcTemplate jdbc;

    private Client jane;
    private Client john;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE users, clients CASCADE");
        jane = clients.save(Client.create("Jane Doe", "11999990000"));
        john = clients.save(Client.create("John Roe", "11988880000"));
        charge(jane.getId(), "45.00");
        charge(john.getId(), "999.00");
    }

    @AfterEach
    void logout() {
        TestSecurityContextHolder.clearContext();
    }

    /** Ledger rows written directly: charging through ClientAccount is for admins. */
    private void charge(UUID clientId, String amount) {
        jdbc.update("INSERT INTO account_entries (id, client_id, entry_type, amount, description, effective_date, recorded_at) "
                        + "VALUES (?, ?, 'CHARGE', ?, 'Pedido', ?, ?)",
                UUID.randomUUID(), clientId, new BigDecimal(amount), LocalDateTime.now().toLocalDate(), LocalDateTime.now());
    }

    private static AuthenticatedUser loginAs(Client client) {
        AuthenticatedUser user = new AuthenticatedUser(UUID.randomUUID(), client.getId(), "x@example.com", Role.CLIENT,
                true, null);
        TestSecurityContextHolder.setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
        return user;
    }

    @Test
    @DisplayName("Shows the logged-in customer's own name and balance")
    void showsOwnAccount() {
        ClientHome home = service.home(loginAs(jane));

        assertEquals("Jane Doe", home.clientName());
        assertEquals(new BigDecimal("45.00"), home.balance());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("The customer area is for customers only")
    void customersOnly() {
        AuthenticatedUser someone = new AuthenticatedUser(UUID.randomUUID(), jane.getId(), "x@example.com",
                Role.CLIENT, true, null);

        assertThrows(AuthorizationDeniedException.class, () -> service.home(someone));
    }

    @Test
    @DisplayName("A customer reads their own account but never another customer's")
    void ownershipOnTheAccount() {
        loginAs(jane);

        assertEquals(new BigDecimal("45.00"), account.balance(jane.getId()));
        assertThrows(AuthorizationDeniedException.class, () -> account.balance(john.getId()));
        assertThrows(AuthorizationDeniedException.class, () -> account.statement(john.getId()));
    }

    @Test
    @DisplayName("A customer cannot change accounts or use admin services, not even their own")
    void adminServicesAreClosed() {
        loginAs(jane);

        assertThrows(AuthorizationDeniedException.class,
                () -> account.adjust(jane.getId(), new BigDecimal("-45.00"), "Quero zerar"));
        assertThrows(AuthorizationDeniedException.class, () -> account.balances());
        assertThrows(AuthorizationDeniedException.class, () -> clientService.list());
    }
}
