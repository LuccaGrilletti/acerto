package br.com.acerto.auth;

import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.auth.AccessLinkService.IssuedLink;
import br.com.acerto.auth.AccessLinkService.LinkDetails;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientRepository;
import br.com.acerto.client.ClientService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issuing and redeeming access links against the real database and encoder. Commits for real, so
 * tables are truncated before each test. Runs as an admin, since issuing is for admins.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "ADMIN")
class AccessLinkServiceIntegrationTest {

    private static final String PASSWORD = "correct horse battery";

    @Autowired
    private AccessLinkService service;

    @Autowired
    private ClientService clientService;

    @Autowired
    private ClientRepository clients;

    @Autowired
    private UserAccountRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID janeId;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE access_links, users, clients CASCADE");
        janeId = clients.save(Client.create("Jane Doe", "11999990000")).getId();
    }

    @Test
    @DisplayName("Stores only the token's hash")
    void storesHash() {
        IssuedLink link = service.issue(janeId);

        String stored = jdbc.queryForObject("SELECT token_hash FROM access_links WHERE client_id = ?", String.class, janeId);
        assertEquals(AccessTokens.hash(link.token()), stored);
        assertNotEquals(link.token(), stored);
        assertFalse(link.passwordReset());
    }

    @Test
    @DisplayName("Redeeming creates the client's user with the chosen e-mail and password")
    void redeemCreatesUser() {
        IssuedLink link = service.issue(janeId);

        assertEquals(Optional.of(new LinkDetails("Jane Doe", Optional.empty())), service.inspect(link.token()));
        service.redeem(link.token(), "Jane@Example.com", PASSWORD);

        UserAccount user = users.findByClientId(janeId).orElseThrow();
        assertEquals("jane@example.com", user.getEmail());
        assertEquals(Role.CLIENT, user.getRole());
        assertTrue(passwordEncoder.matches(PASSWORD, user.passwordHash()));
    }

    @Test
    @DisplayName("A link works only once")
    void singleUse() {
        IssuedLink link = service.issue(janeId);
        service.redeem(link.token(), "jane@example.com", PASSWORD);

        assertEquals(Optional.empty(), service.inspect(link.token()));
        assertThrows(InvalidAccessLinkException.class,
                () -> service.redeem(link.token(), "jane@example.com", "another password"));
    }

    @Test
    @DisplayName("Issuing a new link revokes the one still open")
    void newLinkRevokesOld() {
        IssuedLink first = service.issue(janeId);
        IssuedLink second = service.issue(janeId);

        assertThrows(InvalidAccessLinkException.class, () -> service.redeem(first.token(), "jane@example.com", PASSWORD));
        service.redeem(second.token(), "jane@example.com", PASSWORD);
        assertTrue(users.findByClientId(janeId).isPresent());
    }

    @Test
    @DisplayName("An expired link cannot be used")
    void expiredLink() {
        IssuedLink link = service.issue(janeId);
        jdbc.update("UPDATE access_links SET created_at = created_at - INTERVAL '3 days', "
                + "expires_at = expires_at - INTERVAL '3 days'");

        assertEquals(Optional.empty(), service.inspect(link.token()));
        assertThrows(InvalidAccessLinkException.class, () -> service.redeem(link.token(), "jane@example.com", PASSWORD));
    }

    @Test
    @DisplayName("An unknown token is treated like any unusable link")
    void unknownToken() {
        assertEquals(Optional.empty(), service.inspect("not-a-token"));
        assertThrows(InvalidAccessLinkException.class, () -> service.redeem("not-a-token", "jane@example.com", PASSWORD));
    }

    @Test
    @DisplayName("No link for a deactivated client, and a link stops working when its client is deactivated")
    void deactivatedClient() {
        IssuedLink link = service.issue(janeId);
        clientService.deactivate(janeId);

        assertEquals(Optional.empty(), service.inspect(link.token()));
        assertThrows(InvalidAccessLinkException.class, () -> service.redeem(link.token(), "jane@example.com", PASSWORD));
        assertThrows(InactiveClientException.class, () -> service.issue(janeId));
    }

    @Test
    @DisplayName("For a client with a user, the link only sets a new password and keeps the e-mail")
    void passwordReset() {
        service.redeem(service.issue(janeId).token(), "jane@example.com", PASSWORD);
        IssuedLink reset = service.issue(janeId);

        assertTrue(reset.passwordReset());
        assertEquals(Optional.of("jane@example.com"), service.inspect(reset.token()).orElseThrow().currentEmail());
        service.redeem(reset.token(), "attacker@example.com", "a brand new password");

        UserAccount user = users.findByClientId(janeId).orElseThrow();
        assertEquals("jane@example.com", user.getEmail());
        assertTrue(passwordEncoder.matches("a brand new password", user.passwordHash()));
        assertEquals(1, users.count());
    }

    @Test
    @DisplayName("Refuses an e-mail another user already logs in with, and keeps the link open")
    void duplicateEmail() {
        users.save(UserAccount.admin("owner@example.com", passwordEncoder.encode(PASSWORD)));
        IssuedLink link = service.issue(janeId);

        assertThrows(DuplicateEmailException.class, () -> service.redeem(link.token(), "Owner@example.com", PASSWORD));
        assertTrue(service.inspect(link.token()).isPresent());
    }

    @Test
    @DisplayName("Refuses a weak password and keeps the link open")
    void weakPassword() {
        IssuedLink link = service.issue(janeId);

        assertThrows(WeakPasswordException.class, () -> service.redeem(link.token(), "jane@example.com", "short"));
        assertTrue(service.inspect(link.token()).isPresent());
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    @DisplayName("Only an admin issues links")
    void onlyAdminIssues() {
        assertThrows(AuthorizationDeniedException.class, () -> service.issue(janeId));
    }
}
