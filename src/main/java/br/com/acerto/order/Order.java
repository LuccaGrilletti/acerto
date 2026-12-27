package br.com.acerto.order;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A client's order for one day, with one or more items. Immutable once placed (also enforced by
 * database triggers). The order points to the ledger entries it created: always a charge, plus a
 * payment when paid on the spot.
 * <p>
 * Entity name is CustomerOrder because ORDER is a keyword in JPQL.
 */
@Entity(name = "CustomerOrder")
@Table(name = "orders")
@Immutable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "client_id", nullable = false)
    private UUID clientId;

    @Column(name = "delivery_date", nullable = false)
    private LocalDate deliveryDate;

    @Column(name = "placed_at", nullable = false)
    private LocalDateTime placedAt;

    @Column(name = "charge_entry_id", nullable = false)
    private UUID chargeEntryId;

    @Column(name = "payment_entry_id")
    private UUID paymentEntryId;

    @Enumerated(EnumType.STRING)
    @Column(name = "placed_by", nullable = false, length = 10)
    private OrderActor placedBy;

    /**
     * A set, not a list: items are fetched together with their own collections, and the repeated rows
     * of that join would repeat the items of a list, and so the total.
     */
    @OneToMany(mappedBy = "order", cascade = CascadeType.PERSIST)
    @Getter(AccessLevel.NONE)
    private Set<OrderItem> items = new LinkedHashSet<>();

    private Order(UUID clientId, LocalDate deliveryDate, List<OrderItem> items, UUID chargeEntryId,
                  UUID paymentEntryId, OrderActor placedBy, LocalDateTime placedAt) {
        this.clientId = clientId;
        this.deliveryDate = deliveryDate;
        this.chargeEntryId = chargeEntryId;
        this.paymentEntryId = paymentEntryId;
        this.placedBy = placedBy;
        this.placedAt = placedAt;
        items.forEach(item -> {
            item.attachTo(this);
            this.items.add(item);
        });
    }

    /**
     * Places an order whose items were already validated and whose charge (and payment, if any)
     * were already appended to the ledger for {@link #totalOf(Collection)}.
     */
    public static Order place(UUID clientId, LocalDate deliveryDate, List<OrderItem> items, UUID chargeEntryId,
                              UUID paymentEntryId, OrderActor placedBy, LocalDateTime now) {
        if (clientId == null || deliveryDate == null || chargeEntryId == null || placedBy == null || now == null) {
            throw new IllegalArgumentException("Client, delivery date, charge, who placed it and time are required");
        }
        checkItems(deliveryDate, items);
        return new Order(clientId, deliveryDate, items, chargeEntryId, paymentEntryId, placedBy, now);
    }

    /** Every item must belong to the delivery day; an order needs at least one item. */
    public static void checkItems(LocalDate deliveryDate, List<OrderItem> items) {
        if (items == null || items.isEmpty()) {
            throw new OrderRuleException(OrderRule.EMPTY_ORDER);
        }
        if (items.stream().anyMatch(item -> !item.getOffering().getDate().equals(deliveryDate))) {
            throw new OrderRuleException(OrderRule.OFFERING_NOT_ON_DATE);
        }
    }

    public static BigDecimal totalOf(Collection<OrderItem> items) {
        return items.stream().map(OrderItem::getSubtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal getTotal() {
        return totalOf(items);
    }

    public boolean isPaidOnTheSpot() {
        return paymentEntryId != null;
    }

    /** By dish and size, so an order always reads the same way. Sorted here: the database order is the orders'. */
    public List<OrderItem> getItems() {
        return items.stream()
                .sorted(Comparator.comparing(OrderItem::getDishName).thenComparing(OrderItem::getSize)
                        .thenComparing(item -> String.join(", ", item.getDetails())))
                .toList();
    }
}
