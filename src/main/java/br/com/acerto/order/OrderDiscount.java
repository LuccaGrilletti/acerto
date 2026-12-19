package br.com.acerto.order;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Links a discount entry in the ledger to the order it was granted on. The order keeps its full
 * price; the discount is a separate, explained entry (ADR-0009).
 */
@Entity
@Table(name = "order_discounts")
@Immutable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class OrderDiscount {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "entry_id", nullable = false)
    private UUID entryId;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = OrderCancellation.REASON_MAX_LENGTH)
    private String reason;

    @Column(name = "granted_at", nullable = false)
    private LocalDateTime grantedAt;

    private OrderDiscount(UUID orderId, UUID entryId, BigDecimal amount, String reason, LocalDateTime grantedAt) {
        this.orderId = orderId;
        this.entryId = entryId;
        this.amount = amount;
        this.reason = reason;
        this.grantedAt = grantedAt;
    }

    static OrderDiscount of(Order order, UUID entryId, BigDecimal amount, String reason, LocalDateTime now) {
        if (order == null || order.getId() == null || entryId == null || amount == null || now == null) {
            throw new IllegalArgumentException("Order, entry, amount and time are required");
        }
        return new OrderDiscount(order.getId(), entryId, amount, reason, now);
    }
}
