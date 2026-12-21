package br.com.acerto.order;

import br.com.acerto.account.ClientAccount;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientNotFoundException;
import br.com.acerto.client.ClientRepository;
import br.com.acerto.client.ClientService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class OrderService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final OrderRepository orderRepository;
    private final OrderPlacer placer;
    private final OrderCancellationRepository cancellationRepository;
    private final OrderDiscountRepository discountRepository;
    private final OrderPickupRepository pickupRepository;
    private final OrderCanceller canceller;
    private final CustomerDeadlinePolicy deadlinePolicy;
    private final ClientRepository clientRepository;
    private final ClientService clientService;
    private final ClientAccount account;
    private final Clock clock;

    /**
     * Places an order on behalf of a client. The admin may order for any day, including after the
     * pre-order deadline (ADR-0007), and is not bound by the customer's debt limit (ADR-0013).
     */
    @Transactional
    public Order placeByAdmin(UUID clientId, LocalDate deliveryDate, List<OrderLine> lines, Settlement settlement) {
        if (settlement == null) {
            throw new IllegalArgumentException("Settlement is required");
        }
        Client client = clientService.get(clientId);
        if (!client.isActive()) {
            throw new OrderRuleException(OrderRule.CLIENT_INACTIVE);
        }
        List<OrderItem> items = placer.lockAndBuild(deliveryDate, lines);
        placer.checkStock(items);
        return placer.record(clientId, deliveryDate, items, settlement, OrderActor.ADMIN);
    }

    /**
     * Cancels a whole order, at any time (the admin decides, ADR-0011). Reverses the charge and the
     * discounts given on the order; a payment stays in the account, so money received becomes
     * credit or pays other debts, and never goes back. Stock is freed because remaining stock
     * ignores cancelled orders.
     */
    @Transactional
    public OrderCancellation cancel(UUID orderId, String reason) {
        OrderCancellation.requireReason(reason);
        Order order = orderRepository.lockById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
        return canceller.cancel(order, reason, OrderActor.ADMIN);
    }

    /**
     * Records that the customer picked the order up, for an order in the admin's queue (ADR-0012).
     * The admin may also cancel it instead, through {@link #cancel}.
     */
    @Transactional
    public OrderPickup confirmPickup(UUID orderId) {
        Order order = orderRepository.lockById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
        if (cancellationRepository.existsByOrderId(orderId)) {
            throw new OrderRuleException(OrderRule.ORDER_CANCELLED);
        }
        if (pickupRepository.existsByOrderId(orderId)) {
            throw new OrderRuleException(OrderRule.ALREADY_PICKED_UP);
        }
        return pickupRepository.saveAndFlush(OrderPickup.of(order, OrderActor.ADMIN, LocalDateTime.now(clock)));
    }

    /**
     * Orders whose customer deadline passed with neither a pickup nor a cancellation, oldest first:
     * the admin checks who picked up and settles each one (ADR-0012).
     */
    @Transactional(readOnly = true)
    public List<Order> unsettled() {
        return orderRepository.findUnsettledUpTo(deadlinePolicy.lastClosedDay(LocalDateTime.now(clock)));
    }

    /** Pickups of the given orders, by order id; orders not picked up are absent. */
    @Transactional(readOnly = true)
    public Map<UUID, OrderPickup> pickupsOf(Collection<UUID> orderIds) {
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        return pickupRepository.findByOrderIdIn(orderIds).stream()
                .collect(Collectors.toMap(OrderPickup::getOrderId, Function.identity()));
    }

    /**
     * Grants a courtesy or discount on one order, by value (partial or the whole order). The order
     * keeps its full price; the discount is a separate ledger entry linked to it. It may not exceed
     * what is left of the order without discount, nor what the client owes (ADR-0009).
     */
    @Transactional
    public OrderDiscount grantDiscount(UUID orderId, BigDecimal amount, String reason) {
        String validReason = OrderCancellation.requireReason(reason);
        Order order = get(orderId);
        // Serializes discounts of this client, so the checks below see every committed discount.
        clientRepository.lockById(order.getClientId())
                .orElseThrow(() -> new ClientNotFoundException(order.getClientId()));
        if (cancellationRepository.existsByOrderId(orderId)) {
            throw new OrderRuleException(OrderRule.ORDER_CANCELLED);
        }
        if (amount != null && amount.compareTo(undiscountedAmount(order)) > 0) {
            throw new OrderRuleException(OrderRule.DISCOUNT_EXCEEDS_ORDER);
        }
        String day = order.getDeliveryDate().format(DAY);
        UUID entryId = account.grantDiscount(order.getClientId(), amount,
                "Pedido de " + day + ": " + validReason).getId();
        return discountRepository.save(OrderDiscount.of(order, entryId, amount.setScale(2),
                validReason, LocalDateTime.now(clock)));
    }

    /** Discounts granted on the given orders, by order id; orders without discounts are absent. */
    @Transactional(readOnly = true)
    public Map<UUID, List<OrderDiscount>> discountsOf(Collection<UUID> orderIds) {
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        return discountRepository.findByOrderIdInOrderByGrantedAt(orderIds).stream()
                .collect(Collectors.groupingBy(OrderDiscount::getOrderId));
    }

    /**
     * Order total minus its discounts. Discounts are only reversed when the order is cancelled,
     * and a cancelled order takes no discount, so every discount here is in effect.
     */
    private BigDecimal undiscountedAmount(Order order) {
        BigDecimal discounted = discountRepository.findByOrderIdOrderByGrantedAt(order.getId()).stream()
                .map(OrderDiscount::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return order.getTotal().subtract(discounted);
    }

    /** An order with its items, used to show it or to start a new order from it. */
    @Transactional(readOnly = true)
    public Order get(UUID orderId) {
        return orderRepository.findWithItemsById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    /** Cancellations of the given orders, by order id; orders that are not cancelled are absent. */
    @Transactional(readOnly = true)
    public Map<UUID, OrderCancellation> cancellationsOf(Collection<UUID> orderIds) {
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        return cancellationRepository.findByOrderIdIn(orderIds).stream()
                .collect(Collectors.toMap(OrderCancellation::getOrderId, Function.identity()));
    }

    /** Orders to deliver on a day, in the order they were placed, with items loaded. */
    @Transactional(readOnly = true)
    public List<Order> listOn(LocalDate deliveryDate) {
        return orderRepository.findByDeliveryDateOrderByPlacedAt(deliveryDate);
    }

    /** What can be ordered on a day (published menus) and how much is left of each size. */
    @Transactional(readOnly = true)
    public List<OfferingAvailability> availabilityOn(LocalDate date) {
        return placer.availabilityOn(date);
    }
}
