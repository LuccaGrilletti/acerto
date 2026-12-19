package br.com.acerto.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

    /** {@code email} must already be normalized ({@link Credentials#normalizeEmail}). */
    Optional<UserAccount> findByEmail(String email);

    @Query("select u from UserAccount u where u.clientId = :clientId")
    Optional<UserAccount> findByClientId(@Param("clientId") UUID clientId);

    @Query("select u from UserAccount u where u.clientId in :clientIds")
    List<UserAccount> findByClientIds(@Param("clientIds") Collection<UUID> clientIds);

    boolean existsByRole(Role role);
}
