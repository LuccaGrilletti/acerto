package br.com.acerto.order;

import br.com.acerto.menu.Dish;
import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * One line of an order: a quantity of one offering in one size, with modifiers. The dish name and
 * unit price are copied when the order is placed, so later changes to the dish never alter it.
 */
@Entity
@Table(name = "order_items")
@Immutable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class OrderItem {

    static final int MAX_QUANTITY = 50;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    @Getter(AccessLevel.NONE)
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "offering_id", nullable = false)
    private MenuOffering offering;

    @Column(name = "dish_name", nullable = false, length = 120)
    private String dishName;

    @Enumerated(EnumType.STRING)
    @Column(name = "meal_size", nullable = false, length = 10)
    private MealSize size;

    @Column(nullable = false)
    private int quantity;

    /** The price charged per meal: the offering's promotional price if any, else the dish price. */
    @Column(name = "unit_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal unitPrice;

    /** The dish's full price when sold at a promotional price; null when sold at list price. */
    @Column(name = "list_price", precision = 10, scale = 2)
    private BigDecimal listPrice;

    @ElementCollection
    @CollectionTable(name = "order_item_options", joinColumns = @JoinColumn(name = "order_item_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "dish_option", nullable = false, length = 30)
    @Getter(AccessLevel.NONE)
    private Set<DishOption> options = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "order_item_accompaniments", joinColumns = @JoinColumn(name = "order_item_id"))
    @Getter(AccessLevel.NONE)
    private Set<AccompanimentChange> accompaniments = new HashSet<>();

    private OrderItem(MenuOffering offering, Dish dish, MealSize size, Set<DishOption> options, int quantity,
                      List<AccompanimentChange> accompaniments) {
        this.offering = offering;
        this.dishName = dish.getName();
        this.size = size;
        this.quantity = quantity;
        this.unitPrice = offering.priceFor(size);
        BigDecimal fullPrice = dish.priceFor(size);
        this.listPrice = unitPrice.compareTo(fullPrice) != 0 ? fullPrice : null;
        this.options.addAll(options);
        this.accompaniments.addAll(accompaniments);
    }

    /** The dish as it comes, with its own accompaniments and no extras. */
    public static OrderItem of(MenuOffering offering, MealSize size, Set<DishOption> options, int quantity) {
        return of(offering, size, options, quantity, Set.of(), Set.of());
    }

    /** Validates the line against the offering and its dish, and snapshots names and prices. */
    public static OrderItem of(MenuOffering offering, MealSize size, Set<DishOption> options, int quantity,
                               Set<String> without, Set<String> extras) {
        if (offering == null || size == null) {
            throw new IllegalArgumentException("Offering and size are required");
        }
        if (!offering.isOrderable()) {
            throw new OrderRuleException(OrderRule.MENU_NOT_PUBLISHED);
        }
        if (offering.isSalesClosed()) {
            throw new OrderRuleException(OrderRule.ORDERING_CLOSED, offering.getDish().getName());
        }
        if (quantity < 1 || quantity > MAX_QUANTITY) {
            throw new OrderRuleException(OrderRule.INVALID_QUANTITY);
        }
        Set<DishOption> chosen = options == null || options.isEmpty()
                ? EnumSet.noneOf(DishOption.class)
                : EnumSet.copyOf(options);
        if (chosen.contains(DishOption.PROTEIN_ONLY) && chosen.contains(DishOption.WITHOUT_BEANS)) {
            throw new OrderRuleException(OrderRule.CONFLICTING_OPTIONS);
        }
        Dish dish = offering.getDish();
        for (DishOption option : chosen) {
            if (!dish.allows(option)) {
                throw new OrderRuleException(OrderRule.OPTION_NOT_ALLOWED, dish.getName() + " " + option.getLabel());
            }
        }
        List<AccompanimentChange> changes = new ArrayList<>();
        without.forEach(name -> changes.add(change(dish, name, true)));
        extras.forEach(name -> changes.add(change(dish, name, false)));
        return new OrderItem(offering, dish, size, chosen, quantity, changes);
    }

    /** Only what comes with the dish can be left out, and only what has a price can be added. */
    private static AccompanimentChange change(Dish dish, String name, boolean included) {
        return dish.accompaniment(name)
                .filter(accompaniment -> accompaniment.included() == included)
                .map(accompaniment -> new AccompanimentChange(accompaniment.name(), accompaniment.price()))
                .orElseThrow(() -> new OrderRuleException(OrderRule.ACCOMPANIMENT_CHANGED, dish.getName()));
    }

    public boolean isPromotional() {
        return listPrice != null;
    }

    public BigDecimal getSubtotal() {
        return unitPrice.add(getExtrasPrice()).multiply(BigDecimal.valueOf(quantity));
    }

    /** The added accompaniments of one meal, charged on top of the unit price. */
    public BigDecimal getExtrasPrice() {
        return accompaniments.stream().filter(AccompanimentChange::added).map(AccompanimentChange::price)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What was left out first, then what was added, by name. */
    public List<AccompanimentChange> getAccompaniments() {
        return accompaniments.stream()
                .sorted(Comparator.comparing(AccompanimentChange::added).thenComparing(AccompanimentChange::name))
                .toList();
    }

    /** Everything that sets this meal apart from the plain dish, in words, for screens and the kitchen. */
    public List<String> getDetails() {
        return Stream.concat(options.stream().sorted().map(DishOption::getLabel),
                getAccompaniments().stream().map(AccompanimentChange::label)).toList();
    }

    public Set<DishOption> getOptions() {
        return Collections.unmodifiableSet(options);
    }

    void attachTo(Order order) {
        this.order = order;
    }
}
