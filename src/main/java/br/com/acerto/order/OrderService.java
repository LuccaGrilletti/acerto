package br.com.acerto.order;

import br.com.acerto.account.ClientAccount;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientService;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.MenuOfferingRepository;
import lombok.RequiredArgsConstructor;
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
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OrderService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final OrderRepository orderRepository;
    private final OrderItemRepository itemRepository;
    private final MenuOfferingRepository offeringRepository;
    private final ClientService clientService;
    private final ClientAccount account;
    private final Clock clock;

    /** Identifies a stock bucket: one size of one offering. */
    private record StockKey(UUID offeringId, MealSize size) {
    }

    /**
     * Places an order on behalf of a client. The admin may order for any day, including after the
     * pre-order deadline (ADR-0007). In one transaction: lock the offerings, check stock, append
     * the charge (and the payment when paid on the spot), save the order. Any failure rolls back
     * all of it, so the ledger never holds a charge without its order.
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
                        line.quantity()))
                .toList();
        Order.checkItems(deliveryDate, items);
        checkStock(items, offeringIds);

        BigDecimal total = Order.totalOf(items);
        LocalDateTime now = LocalDateTime.now(clock);
        UUID chargeId = account.charge(clientId, total, "Pedido para " + deliveryDate.format(DAY)).getId();
        UUID paymentId = switch (settlement) {
            case Settlement.PayNow(var method) ->
                    account.receivePayment(clientId, total, method, now.toLocalDate(), "Pago na hora").getId();
            case Settlement.PayLater() -> null;
        };
        return orderRepository.save(Order.place(clientId, deliveryDate, items, chargeId, paymentId, now));
    }

    /** Orders to deliver on a day, in the order they were placed, with items loaded. */
    @Transactional(readOnly = true)
    public List<Order> listOn(LocalDate deliveryDate) {
        return orderRepository.findByDeliveryDateOrderByPlacedAt(deliveryDate);
    }

    /** What can be ordered on a day (published menus) and how much is left of each size. */
    @Transactional(readOnly = true)
    public List<OfferingAvailability> availabilityOn(LocalDate date) {
        List<MenuOffering> offerings = offeringRepository.findOrderableOn(date);
        Map<StockKey, Long> ordered = orderedQuantities(offerings.stream().map(MenuOffering::getId).toList());
        return offerings.stream()
                .map(o -> new OfferingAvailability(o,
                        remaining(o, MealSize.SMALL, ordered), remaining(o, MealSize.LARGE, ordered)))
                .toList();
    }

    /**
     * Must run after the offerings are locked: the sum then sees every committed order, and no
     * other order for these offerings can commit until this transaction ends.
     */
    private void checkStock(List<OrderItem> items, Collection<UUID> offeringIds) {
        Map<StockKey, Long> ordered = orderedQuantities(offeringIds);
        Map<StockKey, Long> requested = items.stream().collect(Collectors.groupingBy(
                item -> new StockKey(item.getOffering().getId(), item.getSize()),
                Collectors.summingLong(OrderItem::getQuantity)));
        Map<UUID, MenuOffering> offerings = items.stream().map(OrderItem::getOffering)
                .collect(Collectors.toMap(MenuOffering::getId, Function.identity(), (a, b) -> a));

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
