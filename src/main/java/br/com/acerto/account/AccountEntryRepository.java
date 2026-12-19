package br.com.acerto.account;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

interface AccountEntryRepository extends JpaRepository<AccountEntry, UUID> {

    List<AccountEntry> findByClientIdOrderByEffectiveDateDescRecordedAtDesc(UUID clientId);

    boolean existsByReversesEntryId(UUID entryId);

    /** The balance is always computed from the entries, never stored (ADR-0004). */
    @Query("select coalesce(sum(e.amount), 0) from AccountEntry e where e.clientId = :clientId")
    BigDecimal balanceOf(@Param("clientId") UUID clientId);

    @Query("select e.clientId as clientId, sum(e.amount) as balance from AccountEntry e group by e.clientId")
    List<ClientBalance> balances();

    interface ClientBalance {
        UUID getClientId();

        BigDecimal getBalance();
    }
}
