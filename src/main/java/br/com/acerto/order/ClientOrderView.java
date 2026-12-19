package br.com.acerto.order;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * An order as its customer sees it (ADR-0012): what was ordered, what it costs after discounts,
 * where it stands and what the customer may still do. Discount reasons stay with the admin.
 */
public record ClientOrderView(UUID id, LocalDate deliveryDate, List<OrderItem> items, BigDecimal total,
                              BigDecimal discounts, Status status, LocalDateTime deadline,
                              boolean canConfirmPickup, boolean canCancel) {

    public enum Status {
        /** Placed, neither picked up nor cancelled. */
        OPEN,
        PICKED_UP,
        CANCELLED
    }

    public ClientOrderView {
        items = List.copyOf(items);
    }

    public BigDecimal toPay() {
        return total.subtract(discounts);
    }
}
