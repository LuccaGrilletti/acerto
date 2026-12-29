package br.com.acerto.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface OnlinePaymentRepository extends JpaRepository<OnlinePayment, UUID> {

    /** Locks the payment until the transaction ends, so two confirmations cannot both credit the client. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from OnlinePayment p where p.id = :id")
    Optional<OnlinePayment> lockById(@Param("id") UUID id);

    Optional<OnlinePayment> findByIdAndClientId(UUID id, UUID clientId);

    /** The client's payments still waiting, latest first. */
    @Query("""
            select p from OnlinePayment p
            where p.clientId = :clientId and p.expiresAt > :now
              and p.status in (OnlinePaymentStatus.CREATED, OnlinePaymentStatus.PENDING)
            order by p.createdAt desc""")
    List<OnlinePayment> findOpen(@Param("clientId") UUID clientId, @Param("now") LocalDateTime now);

    /**
     * Payments to ask the provider about. One without an answer yet is left alone until
     * {@code unansweredBefore}, while the request that created it may still be waiting for it.
     */
    @Query("""
            select p.id from OnlinePayment p
            where p.status = OnlinePaymentStatus.PENDING
               or (p.status = OnlinePaymentStatus.CREATED and p.createdAt < :unansweredBefore)
            order by p.createdAt""")
    List<UUID> findIdsToCheck(@Param("unansweredBefore") LocalDateTime unansweredBefore);

    /** Only payments the provider accepted: nobody could pay the others. */
    @Query("""
            select p.id from OnlinePayment p
            where p.status = OnlinePaymentStatus.EXPIRED and p.expiresAt > :since
              and p.providerOrderId is not null
            order by p.createdAt""")
    List<UUID> findIdsExpiredSince(@Param("since") LocalDateTime since);
}
