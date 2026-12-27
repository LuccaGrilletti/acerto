package br.com.acerto.order;

import br.com.acerto.account.ClientAccount;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.MenuOfferingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The steps of placing an order (ADR-0007), shared by the admin and the customer, who reach them
 * through services with their own rules (ADR-0013). Callers run the steps in one transaction, in
 * this order: {@link #lockAndBuild}, their own checks, {@link #checkStock}, {@link #record}.
 */
@Component
@RequiredArgsConstructor
class OrderPlacer {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final OrderRepository orderRepository;
    private final OrderItemRepository itemRepository;
    private final MenuOfferingRepository offeringRepository;
    private final ClientAccount account;
    private final Clock clock;

    /** Identifies a stock bucket: one size of one offering. */
    private record StockKey(UUID offeringId, MealSize size) {
    }

    /**
     * Locks the offerings of the lines ({@code SELECT ... FOR UPDATE}, in id order to avoid
     * deadlocks) and builds the items, which must all belong to the delivery day. The locks hold
     * until the transaction ends, so no other order for these offerings can commit meanwhile.
     */
    List<OrderItem> lockAndBuild(LocalDate deliveryDate, List<OrderLine> lines) {
        if (lines == null || lines.isEmpty()) {
            throw new OrderRuleException(OrderRule.EMPTY_ORDER);
        }
        Set<UUID> offeringIds = lines.stream().map(OrderLine::offeringId).collect(Collectors.toSet());
        Map<UUID, MenuOffering> offerings = offeringRepository.lockAllByIdIn(offeringIds).stream()
                .collect(Collectors.toMap(MenuOffering::getId, Function.identity()));
        if (offerings.size() != offeringIds.size()) {
            throw new OrderRuleException(OrderRule.OFFERING_NOT_FOUND);
        }
        List<OrderItem> items = lines.stream()
                .map(line -> OrderItem.of(offerings.get(line.offeringId()), line.size(), line.options(),
                        line.quantity(), line.without(), line.extras()))
                .toList();
        Order.checkItems(deliveryDate, items);
        return items;
    }

    /**
     * Must run after {@link #lockAndBuild}: the sum then sees every committed order, and no other
     * order for these offerings can commit until this transaction ends.
     */
    void checkStock(List<OrderItem> items) {
        Map<UUID, MenuOffering> offerings = items.stream().map(OrderItem::getOffering)
                .collect(Collectors.toMap(MenuOffering::getId, Function.identity(), (a, b) -> a));
        Map<StockKey, Long> ordered = orderedQuantities(offerings.keySet());
        Map<StockKey, Long> requested = items.stream().collect(Collectors.groupingBy(
                item -> new StockKey(item.getOffering().getId(), item.getSize()),
                Collectors.summingLong(OrderItem::getQuantity)));

        requested.forEach((key, quantity) -> {
            MenuOffering offering = offerings.get(key.offeringId());
            long alreadyOrdered = ordered.getOrDefault(key, 0L);
            if (!offering.hasStockFor(key.size(), alreadyOrdered, quantity)) {
                long left = Math.max(0, offering.stockFor(key.size()) - alreadyOrdered);
                throw new OrderRuleException(OrderRule.OUT_OF_STOCK, "%s %s (restam %d)".formatted(
                        offering.getDish().getName(), key.size().getLabel(), left));
            }
        });
    }

    /**
     * Appends the charge (and the payment when paid on the spot) and saves the order. Any failure
     * rolls back all of it with the caller's transaction, so the ledger never holds a charge
     * without its order.
     */
    Order record(UUID clientId, LocalDate deliveryDate, List<OrderItem> items, Settlement settlement,
                 OrderActor placedBy) {
        BigDecimal total = Order.totalOf(items);
        LocalDateTime now = LocalDateTime.now(clock);
        UUID chargeId = account.charge(clientId, total, "Pedido para " + deliveryDate.format(DAY)).getId();
        UUID paymentId = switch (settlement) {
            case Settlement.PayNow(var method) ->
                    account.receivePayment(clientId, total, method, now.toLocalDate(), "Pago na hora").getId();
            case Settlement.PayLater() -> null;
        };
        return orderRepository.save(Order.place(clientId, deliveryDate, items, chargeId, paymentId, placedBy, now));
    }

    /** What can be ordered on a day (published menus) and how much is left of each size. */
    List<OfferingAvailability> availabilityOn(LocalDate date) {
        return availabilityOf(offeringRepository.findOrderableOn(date));
    }

    /** How much is left of each size of the offerings, in the given order. */
    List<OfferingAvailability> availabilityOf(List<MenuOffering> offerings) {
        Map<StockKey, Long> ordered = orderedQuantities(offerings.stream().map(MenuOffering::getId).toList());
        return offerings.stream()
                .map(o -> new OfferingAvailability(o,
                        remaining(o, MealSize.SMALL, ordered), remaining(o, MealSize.LARGE, ordered)))
                .toList();
    }

    private Map<StockKey, Long> orderedQuantities(Collection<UUID> offeringIds) {
        if (offeringIds.isEmpty()) {
            return Map.of();
        }
        return itemRepository.sumOrderedByOffering(offeringIds).stream().collect(Collectors.toMap(
                q -> new StockKey(q.getOfferingId(), q.getSize()),
                OrderItemRepository.OrderedQuantity::getQuantity));
    }

    private static Long remaining(MenuOffering offering, MealSize size, Map<StockKey, Long> ordered) {
        Integer stock = offering.stockFor(size);
        if (stock == null) {
            return null;
        }
        return Math.max(0, stock - ordered.getOrDefault(new StockKey(offering.getId(), size), 0L));
    }
}
