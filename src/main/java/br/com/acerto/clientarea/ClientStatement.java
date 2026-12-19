package br.com.acerto.clientarea;

import br.com.acerto.account.AccountEntry;
import br.com.acerto.account.AccountStatement;
import br.com.acerto.account.EntryType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The statement as the customer sees it (ADR-0012): what happened and how much, never the reasons
 * the admin wrote. Built from the ledger here, so the customer's page never receives an entry and
 * cannot leak its description by mistake. Only order charges keep their text, which the system
 * writes ("Pedido para ...").
 */
public record ClientStatement(BigDecimal balance, List<Line> lines) {

    /** One entry: when, what, and the signed effect on what the customer owes. */
    public record Line(LocalDate date, String label, BigDecimal amount, boolean cancelled) {
    }

    public ClientStatement {
        lines = List.copyOf(lines);
    }

    static ClientStatement of(AccountStatement statement) {
        Map<UUID, AccountEntry> byId = statement.entries().stream()
                .collect(Collectors.toMap(AccountEntry::getId, Function.identity()));
        List<Line> lines = statement.entries().stream()
                .map(entry -> new Line(entry.getEffectiveDate(), labelOf(entry, byId), entry.getAmount(),
                        statement.isReversed(entry)))
                .toList();
        return new ClientStatement(statement.balance(), lines);
    }

    public boolean owes() {
        return balance.signum() > 0;
    }

    public boolean hasCredit() {
        return balance.signum() < 0;
    }

    private static String labelOf(AccountEntry entry, Map<UUID, AccountEntry> byId) {
        return switch (entry.getType()) {
            case CHARGE -> entry.getDescription();
            case PAYMENT -> entry.getPaymentMethod() == null
                    ? "Pagamento"
                    : "Pagamento (" + entry.getPaymentMethod().getLabel() + ")";
            case ADJUSTMENT -> "Ajuste";
            case DISCOUNT -> "Desconto";
            case REVERSAL -> {
                AccountEntry original = byId.get(entry.getReversesEntryId());
                EntryType reversed = original == null ? null : original.getType();
                yield reversed == EntryType.CHARGE ? "Pedido cancelado"
                        : reversed == EntryType.DISCOUNT ? "Desconto cancelado"
                        : "Cancelamento";
            }
        };
    }
}
