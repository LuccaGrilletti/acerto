package br.com.acerto.account;

import br.com.acerto.client.ClientNotFoundException;
import br.com.acerto.client.ClientRepository;
import br.com.acerto.shared.Money;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * {@link ClientAccount} backed by the append-only {@code account_entries} table (ADR-0001).
 */
@Service
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
class LedgerClientAccount implements ClientAccount {

    private static final String REVERSES_CONSTRAINT = "uq_account_entries_reverses";

    private final AccountEntryRepository repository;
    private final ClientRepository clientRepository;
    private final Clock clock;

    // A customer placing their own order is charged for it (ADR-0013); ClientOrders checks the
    // ordering window and the debt limit first, and the amount is the total of the order's items.
    @PreAuthorize("hasRole('ADMIN') or (hasRole('CLIENT') and principal.actsFor(#clientId))")
    @Override
    @Transactional
    public AccountEntry charge(UUID clientId, BigDecimal amount, String description) {
        requireClient(clientId);
        return repository.save(AccountEntry.charge(clientId, amount, description, now()));
    }

    @Override
    @Transactional
    public AccountEntry receivePayment(UUID clientId, BigDecimal amount, PaymentMethod method, LocalDate paidOn,
                                       String description) {
        requireClient(clientId);
        return repository.save(AccountEntry.payment(clientId, amount, method, paidOn, description, now()));
    }

    @Override
    @Transactional
    public AccountEntry adjust(UUID clientId, BigDecimal signedAmount, String reason) {
        requireClient(clientId);
        return repository.save(AccountEntry.adjustment(clientId, signedAmount, reason, now()));
    }

    @Override
    @Transactional
    public AccountEntry grantDiscount(UUID clientId, BigDecimal amount, String reason) {
        // Lock the client so two discounts at once cannot both pass the debt check.
        clientRepository.lockById(clientId).orElseThrow(() -> new ClientNotFoundException(clientId));
        AccountEntry discount = AccountEntry.discount(clientId, amount, reason, now());
        if (discount.getAmount().negate().compareTo(repository.balanceOf(clientId)) > 0) {
            throw new AccountRuleException(AccountRule.DISCOUNT_EXCEEDS_DEBT);
        }
        return repository.save(discount);
    }

    // A customer cancelling their own order reverses its charge (ADR-0012). The ledger only reverses
    // charges and discounts, and ClientOrders checks the deadline and the order's state first.
    @PreAuthorize("hasRole('ADMIN') or (hasRole('CLIENT') and principal.actsFor(#clientId))")
    @Override
    @Transactional
    public AccountEntry reverse(UUID clientId, UUID entryId, String reason) {
        AccountEntry original = repository.findById(entryId)
                .filter(entry -> entry.getClientId().equals(clientId))
                .orElseThrow(() -> new AccountEntryNotFoundException(entryId));
        if (repository.existsByReversesEntryId(entryId)) {
            throw new AccountRuleException(AccountRule.ALREADY_REVERSED);
        }
        AccountEntry reversal = AccountEntry.reversalOf(original, reason, now());
        try {
            return repository.saveAndFlush(reversal);
        } catch (DataIntegrityViolationException e) {
            // Two reversals of the same entry at the same time: the unique constraint decides.
            if (e.getCause() instanceof ConstraintViolationException cve
                    && REVERSES_CONSTRAINT.equals(cve.getConstraintName())) {
                throw new AccountRuleException(AccountRule.ALREADY_REVERSED);
            }
            throw e;
        }
    }

    // Admins read any account; a customer only their own (ADR-0010). Everything else is admin-only.
    @PreAuthorize("hasRole('ADMIN') or (hasRole('CLIENT') and principal.actsFor(#clientId))")
    @Override
    @Transactional(readOnly = true)
    public BigDecimal balance(UUID clientId) {
        requireClient(clientId);
        return money(repository.balanceOf(clientId));
    }

    @PreAuthorize("hasRole('ADMIN') or (hasRole('CLIENT') and principal.actsFor(#clientId))")
    @Override
    @Transactional(readOnly = true)
    public AccountStatement statement(UUID clientId) {
        requireClient(clientId);
        return new AccountStatement(money(repository.balanceOf(clientId)),
                repository.findByClientIdOrderByEffectiveDateDescRecordedAtDesc(clientId));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, BigDecimal> balances() {
        return repository.balances().stream().collect(Collectors.toUnmodifiableMap(
                AccountEntryRepository.ClientBalance::getClientId, b -> money(b.getBalance())));
    }

    private void requireClient(UUID clientId) {
        if (clientId == null || !clientRepository.existsById(clientId)) {
            throw new ClientNotFoundException(clientId);
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** Sums come back with whatever scale the database picks; always show two decimals. */
    private static BigDecimal money(BigDecimal value) {
        return value.setScale(Money.SCALE);
    }
}
