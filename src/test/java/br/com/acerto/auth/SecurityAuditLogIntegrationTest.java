package br.com.acerto.auth;

import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;


import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

/**
 * The security events that reach the log, through the real filter chain and services: who logged
 * in or failed to, from where, and changes to credentials. Never an e-mail that was typed, a
 * password or a token. The login counters outlive each test, so every test uses its own addresses.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class SecurityAuditLogIntegrationTest {

    private static final String PASSWORD = "correct horse battery";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserAccountRepository users;

    @Autowired
    private ClientRepository clients;

    @Autowired
    private AccessLinkService accessLinkService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SecurityAuditLog auditLog;

    @Autowired
    private TransactionTemplate transaction;

    @BeforeEach
    void cleanTables() {
        jdbc.execute("TRUNCATE access_links, users, clients CASCADE");
        SecurityContextHolder.clearContext();
    }

    private ResultActions login(String email, String password, String address) throws Exception {
        return mvc.perform(post("/login").with(csrf())
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })
                .param("email", email).param("password", password));
    }

    @Test
    @DisplayName("A login is logged with the user's id, role and address")
    void logsLogin(CapturedOutput output) throws Exception {
        UserAccount admin = users.save(UserAccount.admin("audit.ok@example.com", passwordEncoder.encode(PASSWORD)));

        login("audit.ok@example.com", PASSWORD, "198.51.100.1").andExpect(authenticated());

        assertThat(output).contains("Login succeeded: user " + admin.getId() + " (ADMIN) from 198.51.100.1");
    }

    @Test
    @DisplayName("A failed login is logged with its reason and address, never with what was typed")
    void logsFailureWithoutWhatWasTyped(CapturedOutput output) throws Exception {
        users.save(UserAccount.admin("audit.fail@example.com", passwordEncoder.encode(PASSWORD)));

        login("audit.fail@example.com", "a wrong guess", "198.51.100.2").andExpect(redirectedUrl("/login?error"));

        assertThat(output).contains("Login failed (BadCredentialsException) from 198.51.100.2")
                .doesNotContain("audit.fail@example.com")
                .doesNotContain("a wrong guess");
    }

    @Test
    @DisplayName("A login refused by the limits is logged as a failure too")
    void logsThrottledLogin(CapturedOutput output) throws Exception {
        for (int i = 0; i < 6; i++) {
            login("audit.throttled@example.com", "a wrong guess", "198.51.100.3");
        }

        assertThat(output).contains("Login failed (TooManyLoginAttemptsException) from 198.51.100.3");
    }

    @Test
    @DisplayName("A password change is logged with the user and the address")
    void logsPasswordChange(CapturedOutput output) throws Exception {
        UserAccount admin = users.save(UserAccount.admin("audit.change@example.com", passwordEncoder.encode(PASSWORD)));
        MockHttpSession session = (MockHttpSession) login("audit.change@example.com", PASSWORD, "198.51.100.4")
                .andExpect(authenticated()).andReturn().getRequest().getSession(false);

        mvc.perform(post("/password").session(session).with(csrf())
                        .with(request -> {
                            request.setRemoteAddr("198.51.100.4");
                            return request;
                        })
                        .param("currentPassword", PASSWORD)
                        .param("newPassword", "a brand new password")
                        .param("newPasswordConfirmation", "a brand new password"))
                .andExpect(redirectedUrl("/password?changed"));

        assertThat(output).contains("Password changed: user " + admin.getId() + " from 198.51.100.4")
                .doesNotContain("a brand new password");
    }

    @Test
    @DisplayName("Issuing and using an access link are logged with the client and the admin, never the token")
    void logsAccessLinks(CapturedOutput output) {
        Client client = clients.save(Client.create("Jane Doe", "11999990000"));
        UserAccount admin = users.save(UserAccount.admin("audit.admin@example.com", passwordEncoder.encode(PASSWORD)));
        AuthenticatedUser principal = AuthenticatedUser.of(admin, true);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));

        String token = accessLinkService.issue(client.getId()).token();
        SecurityContextHolder.clearContext();
        accessLinkService.redeem(token, "jane.audit@example.com", "a brand new password");

        assertThat(output)
                .contains("Access link issued: client " + client.getId() + " by user " + admin.getId())
                .contains("Access link used: client " + client.getId() + ", login created")
                .doesNotContain(token)
                .doesNotContain("jane.audit@example.com");
    }

    @Test
    @DisplayName("A password reset through an access link is logged as such")
    void logsPasswordReset(CapturedOutput output) {
        Client client = clients.save(Client.create("John Roe", "11999990001"));
        users.save(UserAccount.forClient(client.getId(), "john.audit@example.com", passwordEncoder.encode(PASSWORD)));
        UserAccount admin = users.save(UserAccount.admin("audit.admin2@example.com", passwordEncoder.encode(PASSWORD)));
        AuthenticatedUser principal = AuthenticatedUser.of(admin, true);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        String token = accessLinkService.issue(client.getId()).token();
        SecurityContextHolder.clearContext();

        accessLinkService.redeem(token, null, "a brand new password");

        assertThat(output).contains("Access link used: client " + client.getId() + ", password reset");
    }

    @Test
    @DisplayName("A change is logged only once committed: a rolled-back one never shows as done")
    void rolledBackChangeIsNotLogged(CapturedOutput output) {
        UUID rolledBack = UUID.randomUUID();
        UUID committed = UUID.randomUUID();

        transaction.executeWithoutResult(status -> {
            auditLog.passwordChanged(rolledBack, "198.51.100.5");
            status.setRollbackOnly();
        });
        transaction.executeWithoutResult(status -> auditLog.passwordChanged(committed, "198.51.100.5"));

        assertThat(output).doesNotContain(rolledBack.toString()).contains("Password changed: user " + committed);
    }
}
