package br.com.acerto.order;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What a customer does with their own orders (ADR-0012): see them, say they picked one up, or
 * cancel it until the deadline of its delivery day. Every method takes the client id, which the
 * customer area takes from the session; method security checks it is the logged-in customer's,
 * and an order of another client is treated as not found.
 */
@Service
@PreAuthorize("hasRole('CLIENT') and principal.actsFor(#clientId)")
@RequiredArgsConstructor
public class ClientOrders {

    /** How far back the customer's list goes. */
    static final int HISTORY_DAYS = 30;
    static final String CANCELLED_BY_CLIENT = "Cancelado pelo cliente";

    private final OrderRepository orders;
    private final OrderCancellationRepository cancellations;
    private final OrderPickupRepository pickups;
    private final OrderDiscountRepository discounts;
    private final OrderCanceller canceller;
    private final CustomerDeadlinePolicy deadlinePolicy;
    private final Clock clock;

    /** The customer's orders of the last {@value #HISTORY_DAYS} days and the coming ones, latest first. */
    @Transactional(readOnly = true)
    public List<ClientOrderView> list(UUID clientId) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Order> found = orders.findByClientIdAndDeliveryDateGreaterThanEqualOrderByDeliveryDateDescPlacedAtDesc(
                clientId, now.toLocalDate().minusDays(HISTORY_DAYS));
        List<UUID> ids = found.stream().map(Order::getId).toList();
        if (ids.isEmpty()) {
            return List.of();
        }
        Set<UUID> cancelled = cancellations.findByOrderIdIn(ids).stream()
                .map(OrderCancellation::getOrderId).collect(Collectors.toSet());
        Set<UUID> pickedUp = pickups.findByOrderIdIn(ids).stream()
                .map(OrderPickup::getOrderId).collect(Collectors.toSet());
        Map<UUID, BigDecimal> discounted = discounts.findByOrderIdInOrderByGrantedAt(ids).stream()
                .collect(Collectors.groupingBy(OrderDiscount::getOrderId,
                        Collectors.reducing(BigDecimal.ZERO, OrderDiscount::getAmount, BigDecimal::add)));
        return found.stream()
                .map(order -> view(order, cancelled.contains(order.getId()), pickedUp.contains(order.getId()),
                        discounted.getOrDefault(order.getId(), BigDecimal.ZERO), now))
                .toList();
    }

    /** "Retirei": allowed from the delivery day on, also after the deadline, unless cancelled. */
    @Transactional
    public void confirmPickup(UUID clientId, UUID orderId) {
        Order order = lockOwn(clientId, orderId);
        if (cancellations.existsByOrderId(orderId)) {
            throw new OrderRuleException(OrderRule.ORDER_CANCELLED);
        }
        if (pickups.existsByOrderId(orderId)) {
            throw new OrderRuleException(OrderRule.ALREADY_PICKED_UP);
        }
        pickups.saveAndFlush(OrderPickup.of(order, OrderActor.CLIENT, LocalDateTime.now(clock)));
    }

    /** Cancels until the deadline of the delivery day, unless already picked up. The payment stays as credit. */
    @Transactional
    public void cancel(UUID clientId, UUID orderId) {
        Order order = lockOwn(clientId, orderId);
        if (pickups.existsByOrderId(orderId)) {
            throw new OrderRuleException(OrderRule.ALREADY_PICKED_UP);
        }
        if (!deadlinePolicy.isOpen(order.getDeliveryDate(), LocalDateTime.now(clock))) {
            throw new OrderRuleException(OrderRule.CUSTOMER_DEADLINE_PASSED);
        }
        canceller.cancel(order, CANCELLED_BY_CLIENT, OrderActor.CLIENT);
    }

    private Order lockOwn(UUID clientId, UUID orderId) {
        return orders.lockById(orderId)
                .filter(order -> order.getClientId().equals(clientId))
                .orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    private ClientOrderView view(Order order, boolean cancelled, boolean pickedUp, BigDecimal discount,
                                 LocalDateTime now) {
        ClientOrderView.Status status = cancelled ? ClientOrderView.Status.CANCELLED
                : pickedUp ? ClientOrderView.Status.PICKED_UP
                : ClientOrderView.Status.OPEN;
        boolean open = status == ClientOrderView.Status.OPEN;
        boolean canConfirm = open && !now.toLocalDate().isBefore(order.getDeliveryDate());
        boolean canCancel = open && deadlinePolicy.isOpen(order.getDeliveryDate(), now);
        return new ClientOrderView(order.getId(), order.getDeliveryDate(), order.getItems(), order.getTotal(),
                discount, status, deadlinePolicy.deadlineFor(order.getDeliveryDate()), canConfirm, canCancel);
    }
}
