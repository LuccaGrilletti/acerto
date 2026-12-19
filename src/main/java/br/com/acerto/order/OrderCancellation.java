package br.com.acerto.order;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Records that an order was cancelled, keeping the order itself untouched, and points to the
 * reversal of its charge (ADR-0011). The payment is never reversed: it stays in the account as
 * credit. Older rows may lack the charge reversal or point to a payment reversal (ADR-0008); the
 * column for the latter is kept in the table for that history and no longer mapped.
 */
@Entity
@Table(name = "order_cancellations")
@Immutable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class OrderCancellation {

    static final int REASON_MAX_LENGTH = 200;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(nullable = false, length = REASON_MAX_LENGTH)
    private String reason;

    @Column(name = "cancelled_at", nullable = false)
    private LocalDateTime cancelledAt;

    @Column(name = "charge_reversal_id")
    private UUID chargeReversalId;

    private OrderCancellation(UUID orderId, String reason, UUID chargeReversalId, LocalDateTime cancelledAt) {
        this.orderId = orderId;
        this.reason = reason;
        this.chargeReversalId = chargeReversalId;
        this.cancelledAt = cancelledAt;
    }

    public static OrderCancellation of(Order order, String reason, UUID chargeReversalId, LocalDateTime now) {
        if (order == null || order.getId() == null || now == null) {
            throw new IllegalArgumentException("A saved order and the time are required");
        }
        if (chargeReversalId == null) {
            throw new IllegalArgumentException("Cancelling reverses the order's charge");
        }
        return new OrderCancellation(order.getId(), requireReason(reason), chargeReversalId, now);
    }

    /** Validated before anything is written, so a missing reason leaves the ledger untouched. */
    static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new OrderRuleException(OrderRule.CANCELLATION_REASON_REQUIRED);
        }
        String stripped = reason.strip();
        if (stripped.length() > REASON_MAX_LENGTH) {
            throw new OrderRuleException(OrderRule.CANCELLATION_REASON_TOO_LONG);
        }
        return stripped;
    }
}
