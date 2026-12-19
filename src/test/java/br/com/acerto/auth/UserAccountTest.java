package br.com.acerto.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UserAccountTest {

    private static final UUID CLIENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    @DisplayName("An admin has no client and its e-mail is normalized")
    void createsAdmin() {
        UserAccount admin = UserAccount.admin(" Admin@Example.com", "{bcrypt}hash");

        assertEquals("admin@example.com", admin.getEmail());
        assertEquals(Role.ADMIN, admin.getRole());
        assertEquals(Optional.empty(), admin.clientId());
    }

    @Test
    @DisplayName("A client user belongs to its client")
    void createsClientUser() {
        UserAccount user = UserAccount.forClient(CLIENT_ID, "jane@example.com", "{bcrypt}hash");

        assertEquals(Role.CLIENT, user.getRole());
        assertEquals(Optional.of(CLIENT_ID), user.clientId());
    }

    @Test
    @DisplayName("A client user cannot exist without a client")
    void rejectsClientUserWithoutClient() {
        assertThrows(IllegalArgumentException.class, () -> UserAccount.forClient(null, "jane@example.com", "{bcrypt}hash"));
    }

    @Test
    @DisplayName("Requires a password hash, on creation and on change")
    void requiresHash() {
        assertThrows(IllegalArgumentException.class, () -> UserAccount.admin("admin@example.com", " "));

        UserAccount admin = UserAccount.admin("admin@example.com", "{bcrypt}hash");
        assertThrows(IllegalArgumentException.class, () -> admin.changePassword(null));
    }

    @Test
    @DisplayName("Changing the password replaces the hash")
    void changesPassword() {
        UserAccount admin = UserAccount.admin("admin@example.com", "{bcrypt}old");

        admin.changePassword("{bcrypt}new");

        assertEquals("{bcrypt}new", admin.passwordHash());
    }
}
