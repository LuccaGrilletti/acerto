package br.com.acerto.order;

import br.com.acerto.account.ClientAccount;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The effect of cancelling an order (ADR-0011), shared by the admin and the customer, who reach it
 * through services with their own rules. Reverses the charge and the order's discounts; the payment
 * stays as credit. The caller holds the order's row lock and has checked who may cancel.
 */
@Component
@RequiredArgsConstructor
class OrderCanceller {

    private final OrderCancellationRepository cancellations;
    private final OrderDiscountRepository discounts;
    private final ClientAccount account;
    private final Clock clock;

    OrderCancellation cancel(Order order, String reason, OrderActor by) {
        String validReason = OrderCancellation.requireReason(reason);
        if (cancellations.existsByOrderId(order.getId())) {
            throw new OrderRuleException(OrderRule.ALREADY_CANCELLED);
        }
        String reversalReason = "Pedido cancelado: " + validReason;
        UUID chargeReversal = account.reverse(order.getClientId(), order.getChargeEntryId(), reversalReason).getId();
        // Discounts given on this order go too; otherwise they would linger as undue credit.
        discounts.findByOrderIdOrderByGrantedAt(order.getId())
                .forEach(discount -> account.reverse(order.getClientId(), discount.getEntryId(), reversalReason));
        // The unique constraint on order_id stops a concurrent second cancellation; it fails and rolls back.
        return cancellations.saveAndFlush(OrderCancellation.of(order, validReason, chargeReversal, by,
                LocalDateTime.now(clock)));
    }
}
