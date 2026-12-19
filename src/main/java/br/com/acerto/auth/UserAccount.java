package br.com.acerto.auth;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Optional;
import java.util.UUID;

/**
 * Someone who logs in (ADR-0010). An admin has no client; a client user belongs to exactly one
 * client. The entity only ever sees the password hash: the raw password is checked against the
 * policy and encoded by the service, so it never reaches the domain or the database.
 */
@Entity
@Table(name = "users")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class UserAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = Credentials.EMAIL_MAX_LENGTH)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    @Getter(AccessLevel.NONE)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Role role;

    @Column(name = "client_id")
    @Getter(AccessLevel.NONE)
    private UUID clientId;

    private UserAccount(String email, String passwordHash, Role role, UUID clientId) {
        this.email = Credentials.normalizeEmail(email);
        this.passwordHash = requireHash(passwordHash);
        this.role = role;
        this.clientId = clientId;
    }

    public static UserAccount admin(String email, String passwordHash) {
        return new UserAccount(email, passwordHash, Role.ADMIN, null);
    }

    public static UserAccount forClient(UUID clientId, String email, String passwordHash) {
        if (clientId == null) {
            throw new IllegalArgumentException("A client user needs a client");
        }
        return new UserAccount(email, passwordHash, Role.CLIENT, clientId);
    }

    public void changePassword(String passwordHash) {
        this.passwordHash = requireHash(passwordHash);
    }

    /** The client this user acts as; empty for an admin. */
    public Optional<UUID> clientId() {
        return Optional.ofNullable(clientId);
    }

    String passwordHash() {
        return passwordHash;
    }

    private static String requireHash(String passwordHash) {
        if (passwordHash == null || passwordHash.isBlank()) {
            throw new IllegalArgumentException("Password hash is required");
        }
        return passwordHash;
    }
}
