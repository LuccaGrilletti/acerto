package br.com.acerto.auth;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccessLinkRepository extends JpaRepository<AccessLink, UUID> {

    @Query("select l from AccessLink l where l.tokenHash = :tokenHash")
    Optional<AccessLink> findByTokenHash(@Param("tokenHash") String tokenHash);

    /** Locks the link until the transaction ends, so two submissions cannot both redeem it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from AccessLink l where l.tokenHash = :tokenHash")
    Optional<AccessLink> lockByTokenHash(@Param("tokenHash") String tokenHash);

    @Query("select l from AccessLink l where l.clientId = :clientId and l.usedAt is null and l.revokedAt is null")
    List<AccessLink> findUnclosedByClientId(@Param("clientId") UUID clientId);
}
