package br.com.acerto.account;

import java.math.BigDecimal;
import java.util.List;

/**
 * A client's balance with the entries that explain it, most recent first.
 */
public record AccountStatement(BigDecimal balance, List<AccountEntry> entries) {

    public AccountStatement {
        entries = List.copyOf(entries);
    }

    public boolean owes() {
        return balance.signum() > 0;
    }

    public boolean hasCredit() {
        return balance.signum() < 0;
    }

    /** Discounts and courtesies the client received and that were not reversed. */
    public BigDecimal totalDiscounts() {
        return entries.stream()
                .filter(e -> e.getType() == EntryType.DISCOUNT && !isReversed(e))
                .map(e -> e.getAmount().negate())
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    public boolean isReversed(AccountEntry entry) {
        return entries.stream().anyMatch(e -> entry.getId().equals(e.getReversesEntryId()));
    }

    /** Reversals and entries already reversed cannot be reversed again. */
    public boolean canReverse(AccountEntry entry) {
        return !entry.isReversal() && !isReversed(entry);
    }
}
