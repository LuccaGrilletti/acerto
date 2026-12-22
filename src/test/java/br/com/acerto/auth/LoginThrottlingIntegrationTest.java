package br.com.acerto.auth;

import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The login limits through the real filter chain, with the limits of application.yaml. The counters
 * outlive each test, so every test uses addresses and e-mails of its own.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LoginThrottlingIntegrationTest {

    private static final String PASSWORD = "correct horse battery";
    private static final int PER_EMAIL_AND_NETWORK = 5;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserAccountRepository users;

    @Autowired
    private ClientRepository clients;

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

    private ResultActions login(String email, String password, String address) throws Exception {
        return mvc.perform(post("/login").with(csrf())
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })
                .param("email", email).param("password", password));
    }

    private void failUntilLimit(String email, String address) throws Exception {
        for (int i = 0; i < PER_EMAIL_AND_NETWORK; i++) {
            login(email, "wrong password", address).andExpect(redirectedUrl("/login?error"));
        }
    }

    @Test
    @DisplayName("After too many failures even the right password is refused, but only on that network")
    void refusesRightPassword() throws Exception {
        users.save(UserAccount.admin("owner@example.com", passwordEncoder.encode(PASSWORD)));
        failUntilLimit("owner@example.com", "203.0.113.1");

        login("owner@example.com", PASSWORD, "203.0.113.1")
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/login?throttled"));
        login("owner@example.com", PASSWORD, "203.0.113.2").andExpect(authenticated());
    }

    @Test
    @DisplayName("An e-mail without an account is refused the same way, so the limit reveals nothing")
    void unknownEmailLooksTheSame() throws Exception {
        failUntilLimit("nobody@example.com", "203.0.113.10");

        login("nobody@example.com", PASSWORD, "203.0.113.10")
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/login?throttled"));
    }

    @Test
    @DisplayName("Resetting the password through an access link lets the customer in at once")
    void passwordResetLiftsLimit() throws Exception {
        Client client = clients.save(Client.create("Jane Doe", "11999990000"));
        users.save(UserAccount.forClient(client.getId(), "jane.reset@example.com", passwordEncoder.encode(PASSWORD)));
        failUntilLimit("jane.reset@example.com", "203.0.113.20");
        String token = AccessTokens.generate();
        accessLinks.save(AccessLink.issue(client.getId(), AccessTokens.hash(token), LocalDateTime.now(clock),
                Duration.ofHours(1)));

        accessLinkService.redeem(token, null, "a brand new password");

        login("jane.reset@example.com", "a brand new password", "203.0.113.20").andExpect(authenticated());
    }

    private MockHttpSession openSession(String email, String address) throws Exception {
        return (MockHttpSession) login(email, PASSWORD, address).andExpect(authenticated())
                .andReturn().getRequest().getSession(false);
    }

    private ResultActions changePassword(MockHttpSession session, String current, String chosen, String address)
            throws Exception {
        return mvc.perform(post("/password").session(session).with(csrf())
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })
                .param("currentPassword", current)
                .param("newPassword", chosen).param("newPasswordConfirmation", chosen));
    }

    @Test
    @DisplayName("Changing the password keeps this session, ends the others and retires the old password")
    void changesPassword() throws Exception {
        users.save(UserAccount.admin("change@example.com", passwordEncoder.encode(PASSWORD)));
        MockHttpSession here = openSession("change@example.com", "203.0.113.30");
        MockHttpSession stolen = openSession("change@example.com", "203.0.113.31");

        changePassword(here, PASSWORD, "a brand new password", "203.0.113.30")
                .andExpect(redirectedUrl("/password?changed"));

        mvc.perform(get("/password").session(here)).andExpect(status().isOk());
        mvc.perform(get("/password").session(stolen)).andExpect(redirectedUrl("/login?expired"));
        login("change@example.com", PASSWORD, "203.0.113.30").andExpect(unauthenticated());
        login("change@example.com", "a brand new password", "203.0.113.30").andExpect(authenticated());
    }

    @Test
    @DisplayName("Guessing the current password from an open session hits the login limits")
    void passwordChangeIsLimited() throws Exception {
        users.save(UserAccount.admin("guess@example.com", passwordEncoder.encode(PASSWORD)));
        MockHttpSession session = openSession("guess@example.com", "203.0.113.40");
        for (int i = 0; i < PER_EMAIL_AND_NETWORK; i++) {
            changePassword(session, "wrong password", "a brand new password", "203.0.113.40")
                    .andExpect(model().attributeHasFieldErrorCode("form", "currentPassword", "wrong"));
        }

        changePassword(session, PASSWORD, "a brand new password", "203.0.113.40")
                .andExpect(model().attributeHasFieldErrorCode("form", "currentPassword", "throttled"));
        login("guess@example.com", PASSWORD, "203.0.113.41").andExpect(authenticated());
    }

    @Test
    @DisplayName("The new password must follow the policy and differ from the current one")
    void newPasswordMustBeBetter() throws Exception {
        users.save(UserAccount.admin("policy@example.com", passwordEncoder.encode(PASSWORD)));
        MockHttpSession session = openSession("policy@example.com", "203.0.113.50");

        for (String refused : List.of("1234567890", "policy2026", PASSWORD)) {
            changePassword(session, PASSWORD, refused, "203.0.113.50")
                    .andExpect(model().attributeHasFieldErrorCode("form", "newPassword", "weak"));
        }
    }
}
