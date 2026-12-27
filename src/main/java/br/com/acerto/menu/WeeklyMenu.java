package br.com.acerto.menu;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The menu of one week (Monday to Sunday) and the aggregate root of its offerings: every change
 * to an offering goes through here, so the week-wide rules hold. A published menu is still edited
 * in place, within what its orders allow (ADR-0017).
 */
@Entity
@Table(name = "weekly_menus")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class WeeklyMenu {

    private static final int DAYS_IN_WEEK = 7;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "week_start", nullable = false, unique = true)
    private LocalDate weekStart;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MenuStatus status;

    @OneToMany(mappedBy = "weeklyMenu", cascade = CascadeType.ALL, orphanRemoval = true)
    @Getter(AccessLevel.NONE)
    private List<MenuOffering> offerings = new ArrayList<>();

    private WeeklyMenu(LocalDate weekStart) {
        if (weekStart == null || weekStart.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new MenuRuleException(MenuRule.WEEK_START_NOT_MONDAY);
        }
        this.weekStart = weekStart;
        this.status = MenuStatus.DRAFT;
    }

    public static WeeklyMenu startingOn(LocalDate monday) {
        return new WeeklyMenu(monday);
    }

    public MenuOffering addStockOffering(LocalDate date, Dish dish, int smallQuantity, int largeQuantity) {
        checkOffer(date, dish);
        return add(MenuOffering.stock(this, date, dish, smallQuantity, largeQuantity));
    }

    /**
     * Adds a clearance offering (leftovers at a single price), often for a week already on sale
     * (ADR-0009).
     */
    public MenuOffering addClearanceOffering(LocalDate date, Dish dish, int smallQuantity, int largeQuantity,
                                             BigDecimal priceSmall, BigDecimal priceLarge) {
        checkOffer(date, dish);
        return add(MenuOffering.clearance(this, date, dish, smallQuantity, largeQuantity, priceSmall, priceLarge));
    }

    public MenuOffering addPreOrderOffering(LocalDate date, Dish dish, LocalDateTime orderDeadline) {
        checkOffer(date, dish);
        return add(MenuOffering.preOrder(this, date, dish, orderDeadline));
    }

    /**
     * Removes an offering that never had an order. Order items point to their offering and are never
     * deleted, so even a cancelled order keeps it; {@link #closeSales} is the way out then.
     */
    public void removeOffering(UUID offeringId, boolean everOrdered) {
        MenuOffering offering = offering(offeringId);
        if (everOrdered) {
            throw new MenuRuleException(MenuRule.OFFERING_HAS_ORDERS);
        }
        offerings.remove(offering);
    }

    /** Corrects the fixed quantities of an offering, never below what was already ordered. */
    public void changeStock(UUID offeringId, int smallQuantity, int largeQuantity, OrderedMeals ordered) {
        offering(offeringId).changeStockTo(smallQuantity, largeQuantity, ordered);
    }

    /** Stops new orders of an offering, for customers and the admin alike; existing ones stay valid. */
    public void closeSales(UUID offeringId) {
        MenuOffering offering = offering(offeringId);
        if (isDraft()) {
            throw new MenuRuleException(MenuRule.MENU_NOT_PUBLISHED);
        }
        offering.closeSales();
    }

    public void reopenSales(UUID offeringId) {
        offering(offeringId).reopenSales();
    }

    /**
     * Drops a dish from this menu, used when the dish is deactivated. Published menus keep it,
     * since customers may already rely on it; returns whether anything was removed.
     */
    public boolean dropDishIfDraft(UUID dishId) {
        return isDraft() && offerings.removeIf(o -> o.isDish(dishId));
    }

    /**
     * Sets or clears promotional prices of one offering for its day. The
     * admin may run a promotion at any time, and only orders placed afterwards get the new price
     * (ADR-0009).
     */
    public void setPromotionalPrices(UUID offeringId, BigDecimal small, BigDecimal large) {
        offering(offeringId).setPromotionalPrices(small, large);
    }

    public void publish() {
        requireDraft();
        if (offerings.isEmpty()) {
            throw new MenuRuleException(MenuRule.EMPTY_MENU);
        }
        this.status = MenuStatus.PUBLISHED;
    }

    public boolean isDraft() {
        return status == MenuStatus.DRAFT;
    }

    public LocalDate getWeekEnd() {
        return weekStart.plusDays(DAYS_IN_WEEK - 1L);
    }

    /** The seven days of the week, Monday first. */
    public List<LocalDate> days() {
        return Stream.iterate(weekStart, day -> day.plusDays(1)).limit(DAYS_IN_WEEK).toList();
    }

    /** Offerings of one day, ordered by dish name. */
    public List<MenuOffering> offeringsOn(LocalDate day) {
        return offerings.stream()
                .filter(o -> o.getDate().equals(day))
                .sorted(Comparator.comparing(o -> o.getDish().getName()))
                .toList();
    }

    public List<MenuOffering> getOfferings() {
        return Collections.unmodifiableList(offerings);
    }

    private MenuOffering offering(UUID offeringId) {
        return offerings.stream()
                .filter(o -> o.getId() != null && o.getId().equals(offeringId))
                .findFirst()
                .orElseThrow(() -> new MenuRuleException(MenuRule.OFFERING_NOT_FOUND));
    }

    private void checkOffer(LocalDate date, Dish dish) {
        if (date == null || date.isBefore(weekStart) || date.isAfter(getWeekEnd())) {
            throw new MenuRuleException(MenuRule.DATE_OUTSIDE_WEEK);
        }
        if (!dish.isActive()) {
            throw new MenuRuleException(MenuRule.DISH_INACTIVE);
        }
        if (offerings.stream().anyMatch(o -> o.offers(date, dish))) {
            throw new MenuRuleException(MenuRule.DISH_ALREADY_ON_DAY);
        }
    }

    private void requireDraft() {
        if (!isDraft()) {
            throw new MenuRuleException(MenuRule.MENU_NOT_DRAFT);
        }
    }

    private MenuOffering add(MenuOffering offering) {
        offerings.add(offering);
        return offering;
    }
}
