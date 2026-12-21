package br.com.acerto.order;

import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.SaleMode;
import br.com.acerto.shared.Money;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * Rules for orders placed by customers themselves (ADR-0013). Read from configuration
 * ({@code acerto.order.customer-ordering.*}) for now; an admin settings screen will replace that
 * source, which is why services reach it through {@link CustomerOrderingSettings}.
 *
 * @param stockCutoff time of the delivery day when stock offerings stop taking customer orders
 * @param debtLimit   most a customer may owe after an order; credit (negative balance) counts in
 *                    their favour
 */
@ConfigurationProperties("acerto.order.customer-ordering")
public record CustomerOrderingPolicy(
        @DefaultValue("20:00") LocalTime stockCutoff,
        @DefaultValue("300.00") BigDecimal debtLimit) {

    public CustomerOrderingPolicy {
        if (stockCutoff == null) {
            throw new IllegalArgumentException("stockCutoff is required");
        }
        debtLimit = Money.requirePositive(debtLimit, "debtLimit");
    }

    /**
     * When the offering stops taking customer orders, business-local: the deadline stored on a
     * pre-order, or the stock cutoff of the offering's day. Exclusive, like every deadline here.
     */
    public LocalDateTime closesAt(MenuOffering offering) {
        return offering.getSaleMode() == SaleMode.PRE_ORDER
                ? offering.getOrderDeadline()
                : offering.getDate().atTime(stockCutoff);
    }

    public boolean isOpen(MenuOffering offering, LocalDateTime now) {
        return now.isBefore(closesAt(offering));
    }

    /** Whether owing {@code balance} and adding {@code orderTotal} would go over the limit. */
    public boolean exceedsDebtLimit(BigDecimal balance, BigDecimal orderTotal) {
        return balance.add(orderTotal).compareTo(debtLimit) > 0;
    }

    /**
     * The stock cutoff may not be after the customer's deadline of the same day (ADR-0012):
     * otherwise an order placed in between could no longer be cancelled and would land straight in
     * the admin's queue.
     */
    public void requireConsistentWith(CustomerDeadlinePolicy deadlines) {
        if (stockCutoff.isAfter(deadlines.customerDeadline())) {
            throw new IllegalStateException("acerto.order.customer-ordering.stock-cutoff (" + stockCutoff
                    + ") must not be after acerto.order.customer-deadline (" + deadlines.customerDeadline() + ")");
        }
    }
}
