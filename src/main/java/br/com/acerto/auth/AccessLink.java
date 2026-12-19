package br.com.acerto.auth;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A single-use link that lets a client choose a login, or a new password when they already have
 * one (ADR-0010). Only the token's hash is kept. A link is open until it is used, revoked by a
 * newer link or past its expiry; once closed it never opens again.
 */
@Entity
@Table(name = "access_links")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class AccessLink {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "client_id", nullable = false)
    private UUID clientId;

    @Column(name = "token_hash", nullable = false, length = 64)
    @Getter(AccessLevel.NONE)
    private String tokenHash;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "used_at")
    private LocalDateTime usedAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    private AccessLink(UUID clientId, String tokenHash, LocalDateTime now, Duration validity) {
        if (clientId == null) {
            throw new IllegalArgumentException("Client is required");
        }
        if (tokenHash == null || tokenHash.isBlank()) {
            throw new IllegalArgumentException("Token hash is required");
        }
        if (validity == null || validity.isNegative() || validity.isZero()) {
            throw new IllegalArgumentException("Validity must be positive");
        }
        this.clientId = clientId;
        this.tokenHash = tokenHash;
        this.createdAt = now;
        this.expiresAt = now.plus(validity);
    }

    public static AccessLink issue(UUID clientId, String tokenHash, LocalDateTime now, Duration validity) {
        return new AccessLink(clientId, tokenHash, now, validity);
    }

    public boolean isOpen(LocalDateTime now) {
        return usedAt == null && revokedAt == null && now.isBefore(expiresAt);
    }

    /** Closes the link for good. Fails if it was already used, revoked or is expired. */
    public void use(LocalDateTime now) {
        if (!isOpen(now)) {
            throw new InvalidAccessLinkException();
        }
        usedAt = now;
    }

    /** Closes the link because a newer one replaces it. Does nothing to a link already closed. */
    public void revoke(LocalDateTime now) {
        if (usedAt == null && revokedAt == null) {
            revokedAt = now;
        }
    }
}
