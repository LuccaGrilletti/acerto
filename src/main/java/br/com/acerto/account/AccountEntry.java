package br.com.acerto.account;

import br.com.acerto.shared.Money;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One line of a client's account. Entries are immutable once written (also enforced by a database
 * trigger); a mistake is corrected with an adjustment or a reversal, never by editing.
 * <p>
 * {@code amount} is the signed effect on what the client owes: charges are positive, payments
 * negative, adjustments either. The balance is the sum of the amounts (ADR-0004). Callers always
 * pass positive amounts for charges and payments; the sign comes from the type.
 * <p>
 * The client is referenced by id only, so the ledger does not depend on the Client aggregate.
 */
@Entity
@Table(name = "account_entries")
@Immutable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class AccountEntry {

    static final int DESCRIPTION_MAX_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "client_id", nullable = false)
    private UUID clientId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 20)
    private EntryType type;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(length = DESCRIPTION_MAX_LENGTH)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 20)
    private PaymentMethod paymentMethod;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    @Column(name = "recorded_at", nullable = false)
    private LocalDateTime recordedAt;

    @Column(name = "reverses_entry_id")
    private UUID reversesEntryId;

    private AccountEntry(UUID clientId, EntryType type, BigDecimal amount, String description,
                         PaymentMethod paymentMethod, LocalDate effectiveDate, LocalDateTime recordedAt,
                         UUID reversesEntryId) {
        if (clientId == null) {
            throw new IllegalArgumentException("Client is required");
        }
        if (recordedAt == null) {
            throw new IllegalArgumentException("Recording time is required");
        }
        this.clientId = clientId;
        this.type = type;
        this.amount = amount;
        this.description = description;
        this.paymentMethod = paymentMethod;
        this.effectiveDate = effectiveDate;
        this.recordedAt = recordedAt;
        this.reversesEntryId = reversesEntryId;
    }

    /** Something the client owes, such as an order. */
    public static AccountEntry charge(UUID clientId, BigDecimal amount, String description, LocalDateTime now) {
        return new AccountEntry(clientId, EntryType.CHARGE, Money.requirePositive(amount, "Charge"),
                requireDescription(description), null, today(now), now, null);
    }

    /**
     * Money received. {@code paidOn} is the day the client paid, which may be earlier than the day
     * it is recorded, but never later.
     */
    public static AccountEntry payment(UUID clientId, BigDecimal amount, PaymentMethod method, LocalDate paidOn,
                                       String description, LocalDateTime now) {
        if (method == null) {
            throw new IllegalArgumentException("Payment method is required");
        }
        if (paidOn == null) {
            throw new IllegalArgumentException("Payment date is required");
        }
        if (paidOn.isAfter(today(now))) {
            throw new AccountRuleException(AccountRule.PAYMENT_DATE_IN_FUTURE);
        }
        return new AccountEntry(clientId, EntryType.PAYMENT, Money.requirePositive(amount, "Payment").negate(),
                optionalDescription(description), method, paidOn, now, null);
    }

    /** A correction: positive increases what the client owes, negative decreases it. */
    public static AccountEntry adjustment(UUID clientId, BigDecimal signedAmount, String reason, LocalDateTime now) {
        return new AccountEntry(clientId, EntryType.ADJUSTMENT, Money.requireNonZero(signedAmount, "Adjustment"),
                requireReason(reason), null, today(now), now, null);
    }

    /** A courtesy or discount: {@code amount} is positive and lowers what the client owes. */
    public static AccountEntry discount(UUID clientId, BigDecimal amount, String reason, LocalDateTime now) {
        return new AccountEntry(clientId, EntryType.DISCOUNT, Money.requirePositive(amount, "Discount").negate(),
                requireReason(reason), null, today(now), now, null);
    }

    /**
     * Cancels a charge or discount with the opposite amount, when its order is cancelled (ADR-0011).
     * Payments are never reversed, so money received always stays with the client as credit;
     * adjustments are corrected with another adjustment. Whether the entry was already reversed is
     * checked by the caller (it needs the other entries) and backed by a unique constraint.
     */
    public static AccountEntry reversalOf(AccountEntry original, String reason, LocalDateTime now) {
        if (original.getId() == null) {
            throw new IllegalArgumentException("Only a saved entry can be reversed");
        }
        if (original.getType() != EntryType.CHARGE && original.getType() != EntryType.DISCOUNT) {
            throw new AccountRuleException(AccountRule.ONLY_CHARGES_AND_DISCOUNTS_REVERSIBLE);
        }
        return new AccountEntry(original.getClientId(), EntryType.REVERSAL, original.getAmount().negate(),
                requireReason(reason), null, today(now), now, original.getId());
    }

    public boolean isReversal() {
        return type == EntryType.REVERSAL;
    }

    private static LocalDate today(LocalDateTime now) {
        if (now == null) {
            throw new IllegalArgumentException("Recording time is required");
        }
        return now.toLocalDate();
    }

    private static String requireDescription(String description) {
        String value = optionalDescription(description);
        if (value == null) {
            throw new IllegalArgumentException("Description is required");
        }
        return value;
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new AccountRuleException(AccountRule.REASON_REQUIRED);
        }
        return optionalDescription(reason);
    }

    private static String optionalDescription(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        String stripped = description.strip();
        if (stripped.length() > DESCRIPTION_MAX_LENGTH) {
            throw new IllegalArgumentException("Description is too long");
        }
        return stripped;
    }
}
