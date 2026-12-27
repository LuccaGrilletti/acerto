package br.com.acerto.auth;

import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientRepository;
import br.com.acerto.client.ClientService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

/**
 * Form login against the real database and password encoder: e-mail lookup, roles, the
 * deactivated-client rule and the database constraints on users. Commits for real, so tables are
 * truncated before each test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthenticationIntegrationTest {

    private static final String PASSWORD = "correct horse battery";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserAccountRepository users;

    @Autowired
    private ClientRepository clients;

    @Autowired
    private ClientService clientService;

    @Autowired
    private AccessLinkService accessLinkService;

    @Autowired
    private AccessLinkRepository accessLinks;

    @Autowired
    private Clock clock;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanTables() {
        jdbc.execute("TRUNCATE access_links, users, clients CASCADE");
    }

    /**
     * Runs a call to an admin service. Not a class-level @WithMockUser, because MockMvc would then
     * send that mock admin instead of the session under test.
     */
    private static void asAdmin(Runnable call) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext admin = SecurityContextHolder.createEmptyContext();
        admin.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("admin", null,
                List.of(new SimpleGrantedAuthority(Role.ADMIN.authority()))));
        SecurityContextHolder.setContext(admin);
        try {
            call.run();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    private UserAccount saveAdmin(String email) {
        return users.save(UserAccount.admin(email, passwordEncoder.encode(PASSWORD)));
    }

    private Client saveClientWithUser(String email) {
        Client client = clients.save(Client.create("Jane Doe", "11999990000"));
        users.save(UserAccount.forClient(client.getId(), email, passwordEncoder.encode(PASSWORD)));
        return client;
    }

    @Test
    @DisplayName("An admin logs in with e-mail and password, in any letter case")
    void adminLogsIn() throws Exception {
        saveAdmin("admin@example.com");

        mvc.perform(formLogin().userParameter("email").user(" Admin@Example.com").password(PASSWORD))
                .andExpect(authenticated().withRoles("ADMIN"))
                .andExpect(redirectedUrl("/"));
    }

    @Test
    @DisplayName("A customer logs in as a client user")
    void clientLogsIn() throws Exception {
        saveClientWithUser("jane@example.com");

        mvc.perform(formLogin().userParameter("email").user("jane@example.com").password(PASSWORD))
                .andExpect(authenticated().withRoles("CLIENT"));
    }

    /** Where a login lands after the same browser, logged out, was sent to the login page by {@code path}. */
    private String landingAfterOpening(String path, String email) throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get(path).session(session).accept(MediaType.TEXT_HTML)).andExpect(redirectedUrl("/login"));

        return mvc.perform(post("/login").session(session).with(csrf()).param("email", email).param("password", PASSWORD))
                .andExpect(authenticated())
                .andReturn().getResponse().getRedirectedUrl();
    }

    @Test
    @DisplayName("A login never lands on a page of the other role that was open before it")
    void loginIgnoresPageOfAnotherRole() throws Exception {
        saveAdmin("admin@example.com");
        saveClientWithUser("jane@example.com");

        assertEquals("/", landingAfterOpening("/client", "admin@example.com"));
        assertEquals("/", landingAfterOpening("/client/order", "admin@example.com"));
        assertEquals("/", landingAfterOpening("/admin/orders", "jane@example.com"));
    }

    @Test
    @DisplayName("A login goes on to the page of the user's own area that asked for it")
    void loginReturnsToOwnPage() throws Exception {
        saveAdmin("admin@example.com");
        saveClientWithUser("jane@example.com");

        assertTrue(landingAfterOpening("/admin/accounts", "admin@example.com").contains("/admin/accounts"));
        assertTrue(landingAfterOpening("/client/orders", "jane@example.com").contains("/client/orders"));
    }

    @Test
    @DisplayName("Home sends each role to its own area")
    void homeByRole() throws Exception {
        saveAdmin("admin@example.com");
        saveClientWithUser("jane@example.com");

        mvc.perform(get("/").session(login("admin@example.com"))).andExpect(redirectedUrl("/admin/orders"));
        mvc.perform(get("/").session(login("jane@example.com"))).andExpect(redirectedUrl("/client"));
    }

    private MockHttpSession login(String email) throws Exception {
        return (MockHttpSession) mvc.perform(formLogin().userParameter("email").user(email).password(PASSWORD))
                .andReturn().getRequest().getSession(false);
    }

    @Test
    @DisplayName("A wrong password and an unknown e-mail fail the same way")
    void failuresLookTheSame() throws Exception {
        saveAdmin("admin@example.com");

        mvc.perform(formLogin().userParameter("email").user("admin@example.com").password("wrong password"))
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/login?error"));
        mvc.perform(formLogin().userParameter("email").user("nobody@example.com").password(PASSWORD))
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    @DisplayName("A deactivated client cannot log in, and the failure looks like any other")
    void deactivatedClientCannotLogIn() throws Exception {
        Client client = saveClientWithUser("jane@example.com");
        client.deactivate();
        clients.save(client);

        mvc.perform(formLogin().userParameter("email").user("jane@example.com").password(PASSWORD))
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    @DisplayName("Deactivating a client ends the sessions already open")
    void deactivationEndsSessions() throws Exception {
        Client client = saveClientWithUser("jane@example.com");
        MockHttpSession session = (MockHttpSession) mvc
                .perform(formLogin().userParameter("email").user("jane@example.com").password(PASSWORD))
                .andExpect(authenticated())
                .andReturn().getRequest().getSession(false);

        asAdmin(() -> clientService.deactivate(client.getId()));

        mvc.perform(get("/").session(session))
                .andExpect(redirectedUrl("/login?expired"));
    }

    @Test
    @DisplayName("A password reset ends the sessions opened with the old password")
    void passwordResetEndsSessions() throws Exception {
        Client client = saveClientWithUser("jane@example.com");
        MockHttpSession session = (MockHttpSession) mvc
                .perform(formLogin().userParameter("email").user("jane@example.com").password(PASSWORD))
                .andReturn().getRequest().getSession(false);
        String token = AccessTokens.generate();
        accessLinks.save(AccessLink.issue(client.getId(), AccessTokens.hash(token), LocalDateTime.now(clock), Duration.ofHours(1)));

        accessLinkService.redeem(token, null, "a brand new password");

        mvc.perform(get("/").session(session)).andExpect(redirectedUrl("/login?expired"));
        mvc.perform(formLogin().userParameter("email").user("jane@example.com").password(PASSWORD))
                .andExpect(unauthenticated());
        mvc.perform(formLogin().userParameter("email").user("jane@example.com").password("a brand new password"))
                .andExpect(authenticated());
    }

    @Test
    @DisplayName("Stores a BCrypt hash, never the password")
    void storesHash() {
        UserAccount admin = saveAdmin("admin@example.com");

        String stored = jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, admin.getId());
        assertTrue(stored.startsWith("{bcrypt}"));
        assertFalse(stored.contains(PASSWORD));
    }

    @Test
    @DisplayName("The database refuses the same e-mail in another letter case")
    void emailIsUniqueIgnoringCase() {
        saveAdmin("admin@example.com");

        // Raw SQL skips the application's normalization, so only the index stands in the way.
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO users (id, email, password_hash, role) VALUES (?, 'Admin@Example.com', 'x', 'ADMIN')",
                UUID.randomUUID()));
    }

    @Test
    @DisplayName("The database refuses an admin with a client and a client user without one")
    void roleMatchesClient() {
        Client client = clients.save(Client.create("Jane Doe", "11999990000"));

        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO users (id, email, password_hash, role, client_id) VALUES (?, 'a@example.com', 'x', 'ADMIN', ?)",
                UUID.randomUUID(), client.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO users (id, email, password_hash, role) VALUES (?, 'b@example.com', 'x', 'CLIENT')",
                UUID.randomUUID()));
    }

    @Test
    @DisplayName("The database refuses a second user for the same client")
    void oneUserPerClient() {
        Client client = saveClientWithUser("jane@example.com");

        assertThrows(DataIntegrityViolationException.class, () ->
                users.saveAndFlush(UserAccount.forClient(client.getId(), "other@example.com", "{bcrypt}x")));
    }

    @Test
    @DisplayName("Bootstrap creates the first admin from configuration, and only while none exists")
    void bootstrapsFirstAdmin() {
        new AdminBootstrap(new AdminBootstrap.Properties("Owner@Example.com", PASSWORD), users, passwordEncoder).run(null);

        UserAccount admin = users.findByEmail("owner@example.com").orElseThrow();
        assertEquals(Role.ADMIN, admin.getRole());
        assertTrue(passwordEncoder.matches(PASSWORD, admin.passwordHash()));

        new AdminBootstrap(new AdminBootstrap.Properties("second@example.com", PASSWORD), users, passwordEncoder).run(null);
        assertEquals(1, users.count());
    }

    @Test
    @DisplayName("Bootstrap does nothing without configuration and refuses a weak password")
    void bootstrapNeedsConfiguration() {
        new AdminBootstrap(new AdminBootstrap.Properties(null, null), users, passwordEncoder).run(null);
        assertEquals(0, users.count());

        AdminBootstrap weak = new AdminBootstrap(new AdminBootstrap.Properties("owner@example.com", "short"), users,
                passwordEncoder);
        assertThrows(WeakPasswordException.class, () -> weak.run(null));
        assertEquals(0, users.count());
    }
}
