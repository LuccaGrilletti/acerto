package br.com.acerto.order;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Records that an order was cancelled, keeping the order itself untouched. Points to the ledger
 * reversals it created; a reversal id is null when that entry had already been reversed through
 * the account (a courtesy or discount), so cancelling never reverses anything twice.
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

    @Column(name = "payment_reversal_id")
    private UUID paymentReversalId;

    private OrderCancellation(UUID orderId, String reason, UUID chargeReversalId, UUID paymentReversalId,
                              LocalDateTime cancelledAt) {
        this.orderId = orderId;
        this.reason = reason;
        this.chargeReversalId = chargeReversalId;
        this.paymentReversalId = paymentReversalId;
        this.cancelledAt = cancelledAt;
    }

    public static OrderCancellation of(Order order, String reason, UUID chargeReversalId, UUID paymentReversalId,
                                       LocalDateTime now) {
        if (order == null || order.getId() == null || now == null) {
            throw new IllegalArgumentException("A saved order and the time are required");
        }
        if (paymentReversalId != null && !order.isPaidOnTheSpot()) {
            throw new IllegalArgumentException("An order without payment has no payment to reverse");
        }
        return new OrderCancellation(order.getId(), requireReason(reason), chargeReversalId, paymentReversalId, now);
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

    /** The charge had been reversed through the account before the order was cancelled. */
    public boolean isChargeReversedBefore() {
        return chargeReversalId == null;
    }
}
