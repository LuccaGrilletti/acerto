package br.com.acerto.menu;

import br.com.acerto.shared.Money;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A dish offered on one day of a weekly menu. Created and removed only through {@link WeeklyMenu},
 * which owns the rules that involve the whole week.
 */
@Entity
@Table(name = "menu_offerings")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class MenuOffering {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "weekly_menu_id", nullable = false)
    @Getter(AccessLevel.NONE)
    private WeeklyMenu weeklyMenu;

    @Column(name = "offering_date", nullable = false)
    private LocalDate date;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "dish_id", nullable = false)
    private Dish dish;

    @Enumerated(EnumType.STRING)
    @Column(name = "sale_mode", nullable = false, length = 20)
    private SaleMode saleMode;

    /** Fixed stock of P meals; null for pre-order. */
    @Column(name = "small_quantity")
    private Integer smallQuantity;

    /** Fixed stock of G meals; null for pre-order. */
    @Column(name = "large_quantity")
    private Integer largeQuantity;

    /** Last moment to place a pre-order, business-local; null for stock. */
    @Column(name = "order_deadline")
    private LocalDateTime orderDeadline;

    /** Part of a clearance sale ("saldão"): leftovers sold at a single P/G price. */
    @Column(nullable = false)
    private boolean clearance;

    /** Promotional price of P for this day only; null uses the dish price. */
    @Column(name = "promo_price_small", precision = 10, scale = 2)
    private BigDecimal promoPriceSmall;

    /** Promotional price of G for this day only; null uses the dish price. */
    @Column(name = "promo_price_large", precision = 10, scale = 2)
    private BigDecimal promoPriceLarge;

    /** No new orders, although the menu is published; the orders it has stay valid (ADR-0017). */
    @Column(name = "sales_closed", nullable = false)
    private boolean salesClosed;

    private MenuOffering(WeeklyMenu weeklyMenu, LocalDate date, Dish dish, SaleMode saleMode,
                         Integer smallQuantity, Integer largeQuantity, LocalDateTime orderDeadline) {
        this.weeklyMenu = weeklyMenu;
        this.date = date;
        this.dish = dish;
        this.saleMode = saleMode;
        this.smallQuantity = smallQuantity;
        this.largeQuantity = largeQuantity;
        this.orderDeadline = orderDeadline;
    }

    static MenuOffering stock(WeeklyMenu menu, LocalDate date, Dish dish, int smallQuantity, int largeQuantity) {
        requireStock(smallQuantity, largeQuantity);
        return new MenuOffering(menu, date, dish, SaleMode.STOCK, smallQuantity, largeQuantity, null);
    }

    private static void requireStock(int smallQuantity, int largeQuantity) {
        if (smallQuantity < 0 || largeQuantity < 0 || (smallQuantity == 0 && largeQuantity == 0)) {
            throw new MenuRuleException(MenuRule.INVALID_STOCK_QUANTITIES);
        }
    }

    /** A clearance offering: fixed stock from leftovers, sold at the clearance prices. */
    static MenuOffering clearance(WeeklyMenu menu, LocalDate date, Dish dish, int smallQuantity, int largeQuantity,
                                  BigDecimal priceSmall, BigDecimal priceLarge) {
        MenuOffering offering = stock(menu, date, dish, smallQuantity, largeQuantity);
        offering.clearance = true;
        offering.setPromotionalPrices(Money.requirePositive(priceSmall, "Clearance price P"),
                Money.requirePositive(priceLarge, "Clearance price G"));
        return offering;
    }

    static MenuOffering preOrder(WeeklyMenu menu, LocalDate date, Dish dish, LocalDateTime orderDeadline) {
        if (orderDeadline == null || !orderDeadline.isBefore(date.plusDays(1).atStartOfDay())) {
            throw new MenuRuleException(MenuRule.DEADLINE_AFTER_DAY);
        }
        return new MenuOffering(menu, date, dish, SaleMode.PRE_ORDER, null, null, orderDeadline);
    }

    /** The price charged for a size on this day: the promotional price if set, else the dish price. */
    public BigDecimal priceFor(MealSize size) {
        BigDecimal promo = promoPriceFor(size);
        return promo != null ? promo : dish.priceFor(size);
    }

    /** The promotional price of a size, or null when there is none. */
    public BigDecimal promoPriceFor(MealSize size) {
        return size == MealSize.SMALL ? promoPriceSmall : promoPriceLarge;
    }

    public boolean hasPromotion() {
        return promoPriceSmall != null || promoPriceLarge != null;
    }

    /** Sets or clears (null) the promotional prices; allowed on published menus too (ADR-0009). */
    void setPromotionalPrices(BigDecimal small, BigDecimal large) {
        this.promoPriceSmall = small == null ? null : Money.requirePositive(small, "Promotional price P");
        this.promoPriceLarge = large == null ? null : Money.requirePositive(large, "Promotional price G");
    }

    /** The menu this offering belongs to (no proxy initialization). */
    public UUID getMenuId() {
        return weeklyMenu.getId();
    }

    /**
     * Lowers the registered stock, used when leftovers move to a clearance sale: the offering keeps
     * what was ordered and the rest leaves it. Callers lock the offering first (the clearance flow
     * does) and pass at least what was already ordered.
     */
    public void reduceStockTo(int smallQuantity, int largeQuantity) {
        if (saleMode != SaleMode.STOCK) {
            throw new MenuRuleException(MenuRule.NOT_STOCK_OFFERING);
        }
        if (smallQuantity < 0 || largeQuantity < 0
                || smallQuantity > this.smallQuantity || largeQuantity > this.largeQuantity) {
            throw new MenuRuleException(MenuRule.CLEARANCE_INVALID_QUANTITY);
        }
        this.smallQuantity = smallQuantity;
        this.largeQuantity = largeQuantity;
    }

    /**
     * Corrects the registered stock, up or down, but never below what was already ordered. Callers
     * lock the offering first, so no order can come in between.
     */
    void changeStockTo(int smallQuantity, int largeQuantity, OrderedMeals ordered) {
        if (saleMode != SaleMode.STOCK) {
            throw new MenuRuleException(MenuRule.NOT_STOCK_OFFERING);
        }
        requireStock(smallQuantity, largeQuantity);
        if (smallQuantity < ordered.small() || largeQuantity < ordered.large()) {
            throw new MenuRuleException(MenuRule.QUANTITY_BELOW_ORDERED);
        }
        this.smallQuantity = smallQuantity;
        this.largeQuantity = largeQuantity;
    }

    void closeSales() {
        this.salesClosed = true;
    }

    void reopenSales() {
        this.salesClosed = false;
    }

    /** Orders can only be placed on offerings of a published menu. */
    public boolean isOrderable() {
        return weeklyMenu.getStatus() == MenuStatus.PUBLISHED;
    }

    /** Fixed stock of a size, or null for pre-order (no fixed limit). */
    public Integer stockFor(MealSize size) {
        if (saleMode != SaleMode.STOCK) {
            return null;
        }
        return size == MealSize.SMALL ? smallQuantity : largeQuantity;
    }

    /** Whether {@code requested} more meals fit, given what was already ordered. Pre-orders always fit. */
    public boolean hasStockFor(MealSize size, long alreadyOrdered, long requested) {
        Integer stock = stockFor(size);
        return stock == null || alreadyOrdered + requested <= stock;
    }

    boolean offers(LocalDate date, Dish other) {
        return this.date.equals(date) && isDish(other);
    }

    /** Compares by id (safe with Hibernate proxies), or by reference for dishes not yet saved. */
    boolean isDish(Dish other) {
        return dish == other || (dish.getId() != null && dish.getId().equals(other.getId()));
    }

    boolean isDish(UUID dishId) {
        return dish.getId() != null && dish.getId().equals(dishId);
    }
}
