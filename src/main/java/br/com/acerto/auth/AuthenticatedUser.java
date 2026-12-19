package br.com.acerto.auth;

import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The logged-in user, kept in the session. The customer area reads {@link #clientId()} from here
 * and never from the request (ADR-0010). Equality is by user id, which the session registry relies
 * on to find every session of one user.
 */
public final class AuthenticatedUser implements UserDetails, CredentialsContainer {

    private final UUID userId;
    private final UUID clientId;
    private final String email;
    private final Role role;
    private final boolean enabled;
    private String passwordHash;

    public AuthenticatedUser(UUID userId, UUID clientId, String email, Role role, boolean enabled, String passwordHash) {
        this.userId = Objects.requireNonNull(userId);
        this.clientId = clientId;
        this.email = Objects.requireNonNull(email);
        this.role = Objects.requireNonNull(role);
        this.enabled = enabled;
        this.passwordHash = passwordHash;
    }

    static AuthenticatedUser of(UserAccount user, boolean enabled) {
        return new AuthenticatedUser(user.getId(), user.clientId().orElse(null), user.getEmail(), user.getRole(),
                enabled, user.passwordHash());
    }

    public UUID userId() {
        return userId;
    }

    /** The client this user acts as; empty for an admin. */
    public Optional<UUID> clientId() {
        return Optional.ofNullable(clientId);
    }

    /** The client id of a customer. Fails for an admin, who has none. */
    public UUID requireClientId() {
        return clientId().orElseThrow(() -> new IllegalStateException("User " + userId + " is not a client"));
    }

    /** Whether this user is the given client, for ownership checks in method security. */
    public boolean actsFor(UUID clientId) {
        return this.clientId != null && this.clientId.equals(clientId);
    }

    public Role role() {
        return role;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(role.authority()));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    /** Called after a successful login, so the hash does not stay in the session. */
    @Override
    public void eraseCredentials() {
        passwordHash = null;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AuthenticatedUser other && userId.equals(other.userId);
    }

    @Override
    public int hashCode() {
        return userId.hashCode();
    }

    @Override
    public String toString() {
        return "AuthenticatedUser[" + userId + ", " + role + "]";
    }
}
