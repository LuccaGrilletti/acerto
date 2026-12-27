package br.com.acerto.order;

import br.com.acerto.account.ClientAccount;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientNotFoundException;
import br.com.acerto.client.ClientRepository;
import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.MenuOfferingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What a customer does with their own orders: see what is on the menu, review and place an order
 * within the ordering window and the debt limit (ADR-0013), see their orders, say they picked one
 * up, or cancel it until the deadline of its delivery day (ADR-0012). Every method takes the client id, which the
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
    private static final Locale PT_BR = Locale.of("pt", "BR");

    private final OrderRepository orders;
    private final OrderCancellationRepository cancellations;
    private final OrderPickupRepository pickups;
    private final OrderDiscountRepository discounts;
    private final OrderCanceller canceller;
    private final CustomerDeadlinePolicy deadlinePolicy;
    private final OrderPlacer placer;
    private final CustomerOrderingSettings settings;
    private final ClientRepository clients;
    private final ClientAccount account;
    private final MenuOfferingRepository offerings;
    private final Clock clock;

    /** An order that passed every rule, not recorded yet. */
    private record Checked(List<OrderItem> items, BigDecimal total, BigDecimal balance) {
    }

    /** The days, from today on, with at least one offering still taking customer orders, and those dishes. */
    @Transactional(readOnly = true)
    public List<OrderableDay> orderableDays(UUID clientId) {
        CustomerOrderingPolicy policy = settings.current();
        LocalDateTime now = LocalDateTime.now(clock);
        List<MenuOffering> open = offerings.findOrderableFrom(now.toLocalDate()).stream()
                .filter(offering -> now.isBefore(closesAt(offering, policy)))
                .toList();
        Map<LocalDate, List<OrderableDay.DayDish>> dishes = placer.availabilityOf(open).stream()
                .collect(Collectors.groupingBy(available -> available.offering().getDate(), TreeMap::new,
                        Collectors.mapping(available -> new OrderableDay.DayDish(
                                available.offering().getDish().getName(), available.isSoldOut()), Collectors.toList())));
        return dishes.entrySet().stream()
                .map(day -> new OrderableDay(day.getKey(), day.getValue()))
                .toList();
    }

    /**
     * The menu of a day as the customer sees it: each offering with its sizes, prices, what is
     * left and whether it still takes orders. Uses the same window as {@link #place}, so the
     * screen never offers what placing would refuse.
     */
    @Transactional(readOnly = true)
    public CustomerMenu menuFor(UUID clientId, LocalDate date) {
        CustomerOrderingPolicy policy = settings.current();
        LocalDateTime now = LocalDateTime.now(clock);
        List<CustomerMenu.Offering> found = placer.availabilityOn(date).stream()
                .map(availability -> menuOffering(availability, policy, now))
                .toList();
        return new CustomerMenu(date, found);
    }

    /**
     * Checks the order against every rule of {@link #place} and returns it for the customer to
     * review, recording nothing. Not read-only: the checks take the same row locks as placing,
     * which PostgreSQL refuses in a read-only transaction; they are released when it ends.
     */
    @Transactional
    public OrderPreview preview(UUID clientId, LocalDate deliveryDate, List<OrderLine> lines) {
        Checked checked = check(clientId, deliveryDate, lines);
        return new OrderPreview(deliveryDate, checked.items(), checked.total(),
                checked.balance().add(checked.total()), deadlinePolicy.deadlineFor(deliveryDate));
    }

    /**
     * Places an order for the customer, always noted on the account: without online payments, the
     * system cannot tell that the customer paid. Every offering must still take customer orders
     * (its own window, and never past the customer deadline of its day), and the balance after the
     * order may not exceed the debt limit. The client row is locked first, so two orders of the
     * same customer cannot both pass the limit; the offerings are locked after it.
     *
     * @param reviewedTotal the total the customer saw when reviewing; if prices changed since, the
     *                      order is refused, so nobody is charged an amount they did not see
     */
    @Transactional
    public Order place(UUID clientId, LocalDate deliveryDate, List<OrderLine> lines, BigDecimal reviewedTotal) {
        Objects.requireNonNull(reviewedTotal, "reviewedTotal is required");
        Checked checked = check(clientId, deliveryDate, lines);
        if (checked.total().compareTo(reviewedTotal) != 0) {
            throw new OrderRuleException(OrderRule.PRICE_CHANGED);
        }
        return placer.record(clientId, deliveryDate, checked.items(), Settlement.payLater(), OrderActor.CLIENT);
    }

    private Checked check(UUID clientId, LocalDate deliveryDate, List<OrderLine> lines) {
        Client client = clients.lockById(clientId).orElseThrow(() -> new ClientNotFoundException(clientId));
        if (!client.isActive()) {
            throw new OrderRuleException(OrderRule.CLIENT_INACTIVE);
        }
        CustomerOrderingPolicy policy = settings.current();
        LocalDateTime now = LocalDateTime.now(clock);

        List<OrderItem> items = placer.lockAndBuild(deliveryDate, lines);
        items.stream()
                .map(OrderItem::getOffering)
                .filter(offering -> !now.isBefore(closesAt(offering, policy)))
                .findFirst()
                .ifPresent(closed -> {
                    throw new OrderRuleException(OrderRule.ORDERING_CLOSED, closed.getDish().getName());
                });
        placer.checkStock(items);

        BigDecimal balance = account.balance(clientId);
        BigDecimal total = Order.totalOf(items);
        if (policy.exceedsDebtLimit(balance, total)) {
            throw new OrderRuleException(OrderRule.DEBT_LIMIT_EXCEEDED, "limite de %s, saldo atual de %s"
                    .formatted(brl(policy.debtLimit()), brl(balance)));
        }
        return new Checked(items, total, balance);
    }

    /**
     * When an offering stops taking customer orders: its own window (ADR-0013), but never past the
     * customer deadline of its day (ADR-0012). Exclusive, like every deadline here. The screen and
     * the checks both use this, so they cannot disagree.
     */
    private LocalDateTime closesAt(MenuOffering offering, CustomerOrderingPolicy policy) {
        LocalDateTime own = policy.closesAt(offering);
        LocalDateTime deadline = deadlinePolicy.deadlineFor(offering.getDate());
        return own.isBefore(deadline) ? own : deadline;
    }

    private CustomerMenu.Offering menuOffering(OfferingAvailability availability, CustomerOrderingPolicy policy,
                                               LocalDateTime now) {
        MenuOffering offering = availability.offering();
        LocalDateTime closesAt = closesAt(offering, policy);
        boolean open = now.isBefore(closesAt);
        List<CustomerMenu.Choice> choices = new ArrayList<>();
        for (MealSize size : MealSize.values()) {
            Integer stock = offering.stockFor(size);
            if (stock != null && stock == 0) {
                continue;
            }
            BigDecimal price = offering.priceFor(size);
            BigDecimal fullPrice = offering.getDish().priceFor(size);
            choices.add(new CustomerMenu.Choice(size, price, price.compareTo(fullPrice) != 0 ? fullPrice : null,
                    availability.remaining(size), closesAt, open));
        }
        Set<DishOption> options = offering.getDish().getOptions().isEmpty()
                ? EnumSet.noneOf(DishOption.class)
                : EnumSet.copyOf(offering.getDish().getOptions());
        return new CustomerMenu.Offering(offering.getId(), offering.getDish().getName(),
                offering.getDish().getDescription(), offering.getSaleMode(), options,
                offering.getDish().getAccompaniments(), List.copyOf(choices));
    }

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

    /** A new formatter per call: NumberFormat is not thread-safe. */
    private static String brl(BigDecimal amount) {
        return NumberFormat.getCurrencyInstance(PT_BR).format(amount);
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
