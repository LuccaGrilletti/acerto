package br.com.acerto.clientarea;

import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.auth.Role;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ClientAreaServiceIntegrationTest {

    @Autowired
    private ClientAreaService service;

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

    private void charge(UUID clientId, String amount) {
        jdbc.update("INSERT INTO account_entries (id, client_id, entry_type, amount, description, effective_date, recorded_at) "
                        + "VALUES (?, ?, 'CHARGE', ?, 'Pedido', ?, ?)",
                UUID.randomUUID(), clientId, new BigDecimal(amount), LocalDateTime.now().toLocalDate(), LocalDateTime.now());
    }

    private static AuthenticatedUser userOf(Client client) {
        return new AuthenticatedUser(UUID.randomUUID(), client.getId(), "x@example.com", Role.CLIENT, true, null);
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    @DisplayName("Shows the logged-in customer's own name and balance")
    void showsOwnAccount() {
        ClientHome home = service.home(userOf(jane));

        assertEquals("Jane Doe", home.clientName());
        assertEquals(new BigDecimal("45.00"), home.balance());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("Is for customers only")
    void customersOnly() {
        assertThrows(AuthorizationDeniedException.class, () -> service.home(userOf(jane)));
    }
}
