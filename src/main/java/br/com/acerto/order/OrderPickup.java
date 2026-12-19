package br.com.acerto.order;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Records that an order was picked up (ADR-0012): confirmed by the customer, or by the admin when
 * the customer did not answer by the deadline. Once picked up, the customer can no longer cancel.
 */
@Entity
@Table(name = "order_pickups")
@Immutable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class OrderPickup {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "confirmed_by", nullable = false, length = 10)
    private OrderActor confirmedBy;

    @Column(name = "confirmed_at", nullable = false)
    private LocalDateTime confirmedAt;

    private OrderPickup(UUID orderId, OrderActor confirmedBy, LocalDateTime confirmedAt) {
        this.orderId = orderId;
        this.confirmedBy = confirmedBy;
        this.confirmedAt = confirmedAt;
    }

    /** A pickup can only be confirmed from the delivery day on. */
    public static OrderPickup of(Order order, OrderActor confirmedBy, LocalDateTime now) {
        if (order == null || order.getId() == null || confirmedBy == null || now == null) {
            throw new IllegalArgumentException("A saved order, who confirmed and the time are required");
        }
        if (now.toLocalDate().isBefore(order.getDeliveryDate())) {
            throw new OrderRuleException(OrderRule.PICKUP_BEFORE_DELIVERY_DAY);
        }
        return new OrderPickup(order.getId(), confirmedBy, now);
    }
}
