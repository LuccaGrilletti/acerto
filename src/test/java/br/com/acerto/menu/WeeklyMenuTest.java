package br.com.acerto.menu;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class WeeklyMenuTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final LocalDate WEDNESDAY = MONDAY.plusDays(2);
    private static final LocalDate SUNDAY = MONDAY.plusDays(6);
    private static final LocalDateTime TUESDAY_NIGHT = LocalDateTime.of(2026, 12, 22, 23, 59);

    private static Dish dish(String name) {
        Dish dish = Dish.create(name, null, new BigDecimal("20"), new BigDecimal("25"), Set.of());
        ReflectionTestUtils.setField(dish, "id", UUID.randomUUID());
        return dish;
    }

    private static void assertRule(MenuRule expected, Executable action) {
        MenuRuleException e = assertThrows(MenuRuleException.class, action);
        assertEquals(expected, e.getRule());
    }

    @Test
    @DisplayName("Starts as an empty draft on a Monday, covering Monday to Sunday")
    void startsAsDraft() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);

        assertEquals(MenuStatus.DRAFT, menu.getStatus());
        assertTrue(menu.isDraft());
        assertTrue(menu.getOfferings().isEmpty());
        assertEquals(SUNDAY, menu.getWeekEnd());
        assertEquals(7, menu.days().size());
        assertEquals(MONDAY, menu.days().getFirst());
        assertEquals(SUNDAY, menu.days().getLast());
    }

    @Test
    @DisplayName("Rejects a week that does not start on a Monday, or no date at all")
    void rejectsWeekNotStartingOnMonday() {
        assertRule(MenuRule.WEEK_START_NOT_MONDAY, () -> WeeklyMenu.startingOn(WEDNESDAY));
        assertRule(MenuRule.WEEK_START_NOT_MONDAY, () -> WeeklyMenu.startingOn(null));
    }

    @Test
    @DisplayName("Adds a stock offering with fixed P and G quantities")
    void addsStockOffering() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        Dish nhoque = dish("Nhoque");

        MenuOffering offering = menu.addStockOffering(WEDNESDAY, nhoque, 10, 5);

        assertEquals(SaleMode.STOCK, offering.getSaleMode());
        assertEquals(WEDNESDAY, offering.getDate());
        assertSame(nhoque, offering.getDish());
        assertEquals(10, offering.getSmallQuantity());
        assertEquals(5, offering.getLargeQuantity());
        assertNull(offering.getOrderDeadline());
        assertEquals(List.of(offering), menu.getOfferings());
    }

    @Test
    @DisplayName("Accepts stock of only one size")
    void acceptsSingleSizeStock() {
        MenuOffering offering = WeeklyMenu.startingOn(MONDAY).addStockOffering(WEDNESDAY, dish("Nhoque"), 0, 8);

        assertEquals(0, offering.getSmallQuantity());
        assertEquals(8, offering.getLargeQuantity());
    }

    @Test
    @DisplayName("Rejects negative quantities or a stock with no meals")
    void rejectsInvalidStock() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        Dish nhoque = dish("Nhoque");

        assertRule(MenuRule.INVALID_STOCK_QUANTITIES, () -> menu.addStockOffering(WEDNESDAY, nhoque, -1, 5));
        assertRule(MenuRule.INVALID_STOCK_QUANTITIES, () -> menu.addStockOffering(WEDNESDAY, nhoque, 0, 0));
        assertTrue(menu.getOfferings().isEmpty());
    }

    @Test
    @DisplayName("Adds a pre-order offering with its deadline and no quantities")
    void addsPreOrderOffering() {
        MenuOffering offering = WeeklyMenu.startingOn(MONDAY)
                .addPreOrderOffering(WEDNESDAY, dish("Nhoque"), TUESDAY_NIGHT);

        assertEquals(SaleMode.PRE_ORDER, offering.getSaleMode());
        assertEquals(TUESDAY_NIGHT, offering.getOrderDeadline());
        assertNull(offering.getSmallQuantity());
        assertNull(offering.getLargeQuantity());
    }

    @Test
    @DisplayName("Accepts a pre-order deadline on the offering day itself")
    void acceptsDeadlineOnTheDay() {
        LocalDateTime lastMinute = WEDNESDAY.atTime(23, 59, 59);

        MenuOffering offering = WeeklyMenu.startingOn(MONDAY).addPreOrderOffering(WEDNESDAY, dish("Nhoque"), lastMinute);

        assertEquals(lastMinute, offering.getOrderDeadline());
    }

    @Test
    @DisplayName("Rejects a pre-order deadline after the offering day, or missing")
    void rejectsLateDeadline() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        Dish nhoque = dish("Nhoque");

        assertRule(MenuRule.DEADLINE_AFTER_DAY,
                () -> menu.addPreOrderOffering(WEDNESDAY, nhoque, WEDNESDAY.plusDays(1).atStartOfDay()));
        assertRule(MenuRule.DEADLINE_AFTER_DAY, () -> menu.addPreOrderOffering(WEDNESDAY, nhoque, null));
    }

    @Test
    @DisplayName("Accepts the first and last day of the week, rejects days outside it")
    void checksDateWithinWeek() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        Dish nhoque = dish("Nhoque");

        menu.addStockOffering(MONDAY, nhoque, 1, 1);
        menu.addStockOffering(SUNDAY, nhoque, 1, 1);

        assertRule(MenuRule.DATE_OUTSIDE_WEEK, () -> menu.addStockOffering(MONDAY.minusDays(1), nhoque, 1, 1));
        assertRule(MenuRule.DATE_OUTSIDE_WEEK, () -> menu.addStockOffering(SUNDAY.plusDays(1), nhoque, 1, 1));
        assertRule(MenuRule.DATE_OUTSIDE_WEEK, () -> menu.addStockOffering(null, nhoque, 1, 1));
    }

    @Test
    @DisplayName("Rejects a deactivated dish")
    void rejectsInactiveDish() {
        Dish nhoque = dish("Nhoque");
        nhoque.deactivate();

        assertRule(MenuRule.DISH_INACTIVE,
                () -> WeeklyMenu.startingOn(MONDAY).addStockOffering(WEDNESDAY, nhoque, 1, 1));
    }

    @Test
    @DisplayName("Rejects the same dish twice on a day, whatever the sale mode, but allows it on another day")
    void rejectsSameDishTwiceOnADay() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        Dish nhoque = dish("Nhoque");
        menu.addStockOffering(WEDNESDAY, nhoque, 5, 5);

        assertRule(MenuRule.DISH_ALREADY_ON_DAY, () -> menu.addPreOrderOffering(WEDNESDAY, nhoque, TUESDAY_NIGHT));

        menu.addStockOffering(WEDNESDAY.plusDays(1), nhoque, 5, 5);
        assertEquals(2, menu.getOfferings().size());
    }

    @Test
    @DisplayName("Allows several dishes on the same day, listed by dish name")
    void listsOfferingsOfADayByName() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        menu.addStockOffering(WEDNESDAY, dish("Picadinho"), 5, 5);
        menu.addPreOrderOffering(WEDNESDAY, dish("Nhoque"), TUESDAY_NIGHT);
        menu.addStockOffering(MONDAY, dish("Panqueca"), 5, 5);

        List<String> names = menu.offeringsOn(WEDNESDAY).stream().map(o -> o.getDish().getName()).toList();

        assertEquals(List.of("Nhoque", "Picadinho"), names);
        assertTrue(menu.offeringsOn(MONDAY.plusDays(1)).isEmpty());
    }

    @Test
    @DisplayName("Removes an offering by id and rejects an unknown id")
    void removesOffering() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        MenuOffering offering = menu.addStockOffering(WEDNESDAY, dish("Nhoque"), 5, 5);
        UUID offeringId = UUID.randomUUID();
        ReflectionTestUtils.setField(offering, "id", offeringId);

        menu.removeOffering(offeringId, false);

        assertTrue(menu.getOfferings().isEmpty());
        assertRule(MenuRule.OFFERING_NOT_FOUND, () -> menu.removeOffering(offeringId, false));
    }

    @Test
    @DisplayName("A published menu still takes dishes and lets go of those never ordered")
    void editsPublishedMenu() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        Dish nhoque = dish("Nhoque");
        MenuOffering offering = menu.addStockOffering(WEDNESDAY, nhoque, 5, 5);
        ReflectionTestUtils.setField(offering, "id", UUID.randomUUID());

        menu.publish();

        assertEquals(MenuStatus.PUBLISHED, menu.getStatus());
        assertRule(MenuRule.MENU_NOT_DRAFT, menu::publish);
        menu.addStockOffering(MONDAY, nhoque, 1, 1);
        menu.addPreOrderOffering(WEDNESDAY, dish("Panqueca"), TUESDAY_NIGHT);
        assertRule(MenuRule.DISH_ALREADY_ON_DAY, () -> menu.addStockOffering(WEDNESDAY, nhoque, 1, 1));
        assertRule(MenuRule.OFFERING_HAS_ORDERS, () -> menu.removeOffering(offering.getId(), true));
        assertEquals(3, menu.getOfferings().size());
        menu.removeOffering(offering.getId(), false);
        assertEquals(2, menu.getOfferings().size());
    }

    @Test
    @DisplayName("Changes the fixed quantities up or down, but never below what was ordered")
    void changesStock() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        MenuOffering offering = menu.addStockOffering(MONDAY, dish("Nhoque"), 5, 5);
        UUID id = UUID.randomUUID();
        ReflectionTestUtils.setField(offering, "id", id);
        menu.publish();
        OrderedMeals ordered = new OrderedMeals(2, 0);

        menu.changeStock(id, 2, 9, ordered);

        assertEquals(2, offering.getSmallQuantity());
        assertEquals(9, offering.getLargeQuantity());
        assertRule(MenuRule.QUANTITY_BELOW_ORDERED, () -> menu.changeStock(id, 1, 9, ordered));
        assertRule(MenuRule.INVALID_STOCK_QUANTITIES, () -> menu.changeStock(id, 0, 0, OrderedMeals.NONE));
        assertRule(MenuRule.INVALID_STOCK_QUANTITIES, () -> menu.changeStock(id, 3, -1, ordered));
        assertEquals(2, offering.getSmallQuantity());
    }

    @Test
    @DisplayName("Refuses a quantity on a pre-order offering")
    void refusesStockOnPreOrder() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        MenuOffering offering = menu.addPreOrderOffering(WEDNESDAY, dish("Nhoque"), TUESDAY_NIGHT);
        ReflectionTestUtils.setField(offering, "id", UUID.randomUUID());

        assertRule(MenuRule.NOT_STOCK_OFFERING,
                () -> menu.changeStock(offering.getId(), 1, 1, OrderedMeals.NONE));
    }

    @Test
    @DisplayName("Closes and reopens the sales of an offering, only once the menu is published")
    void closesAndReopensSales() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        MenuOffering offering = menu.addStockOffering(MONDAY, dish("Nhoque"), 5, 5);
        UUID id = UUID.randomUUID();
        ReflectionTestUtils.setField(offering, "id", id);
        assertRule(MenuRule.MENU_NOT_PUBLISHED, () -> menu.closeSales(id));
        menu.publish();

        menu.closeSales(id);
        assertTrue(offering.isSalesClosed());
        menu.reopenSales(id);
        assertFalse(offering.isSalesClosed());
    }

    @Test
    @DisplayName("Refuses to publish an empty menu")
    void refusesToPublishEmptyMenu() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);

        assertRule(MenuRule.EMPTY_MENU, menu::publish);
        assertTrue(menu.isDraft());
    }

    @Test
    @DisplayName("Drops every offering of a dish from a draft menu")
    void dropsDishFromDraft() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        Dish nhoque = dish("Nhoque");
        Dish panqueca = dish("Panqueca");
        menu.addStockOffering(MONDAY, nhoque, 5, 5);
        menu.addPreOrderOffering(WEDNESDAY, nhoque, TUESDAY_NIGHT);
        menu.addStockOffering(MONDAY, panqueca, 5, 5);

        assertTrue(menu.dropDishIfDraft(nhoque.getId()));

        assertEquals(1, menu.getOfferings().size());
        assertSame(panqueca, menu.getOfferings().getFirst().getDish());
        assertFalse(menu.dropDishIfDraft(nhoque.getId()));
    }

    @Test
    @DisplayName("Keeps a dish on a published menu")
    void keepsDishOnPublishedMenu() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        Dish nhoque = dish("Nhoque");
        menu.addStockOffering(MONDAY, nhoque, 5, 5);
        menu.publish();

        assertFalse(menu.dropDishIfDraft(nhoque.getId()));
        assertEquals(1, menu.getOfferings().size());
    }

    @Test
    @DisplayName("Does not expose the offerings for outside modification")
    void offeringsAreUnmodifiable() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);

        assertThrows(UnsupportedOperationException.class, () -> menu.getOfferings().clear());
    }

    @Test
    @DisplayName("Offerings become orderable only when the menu is published")
    void orderableOnlyWhenPublished() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        MenuOffering offering = menu.addStockOffering(MONDAY, dish("Nhoque"), 5, 5);
        assertFalse(offering.isOrderable());

        menu.publish();

        assertTrue(offering.isOrderable());
    }

    @Test
    @DisplayName("Stock offerings limit each size; pre-orders have no limit")
    void checksStockPerSize() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        MenuOffering stock = menu.addStockOffering(MONDAY, dish("Nhoque"), 3, 0);
        MenuOffering preOrder = menu.addPreOrderOffering(WEDNESDAY, dish("Panqueca"), TUESDAY_NIGHT);

        assertEquals(3, stock.stockFor(MealSize.SMALL));
        assertEquals(0, stock.stockFor(MealSize.LARGE));
        assertTrue(stock.hasStockFor(MealSize.SMALL, 1, 2));
        assertFalse(stock.hasStockFor(MealSize.SMALL, 2, 2));
        assertFalse(stock.hasStockFor(MealSize.LARGE, 0, 1));
        assertNull(preOrder.stockFor(MealSize.LARGE));
        assertTrue(preOrder.hasStockFor(MealSize.LARGE, 1000, 1000));
    }

    @Test
    @DisplayName("Promotional prices override the dish price per size, even after publishing, and can be cleared")
    void promotionalPrices() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        MenuOffering offering = menu.addStockOffering(MONDAY, dish("Nhoque"), 5, 5);
        UUID id = UUID.randomUUID();
        ReflectionTestUtils.setField(offering, "id", id);
        menu.publish();

        menu.setPromotionalPrices(id, null, new BigDecimal("15"));

        assertTrue(offering.hasPromotion());
        assertEquals(new BigDecimal("20.00"), offering.priceFor(MealSize.SMALL));
        assertEquals(new BigDecimal("15.00"), offering.priceFor(MealSize.LARGE));
        assertNull(offering.promoPriceFor(MealSize.SMALL));

        menu.setPromotionalPrices(id, null, null);
        assertFalse(offering.hasPromotion());
        assertEquals(new BigDecimal("25.00"), offering.priceFor(MealSize.LARGE));
    }

    @Test
    @DisplayName("Rejects an invalid promotional price or an unknown offering")
    void rejectsInvalidPromotion() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        MenuOffering offering = menu.addStockOffering(MONDAY, dish("Nhoque"), 5, 5);
        UUID id = UUID.randomUUID();
        ReflectionTestUtils.setField(offering, "id", id);

        assertThrows(IllegalArgumentException.class, () -> menu.setPromotionalPrices(id, BigDecimal.ZERO, null));
        assertRule(MenuRule.OFFERING_NOT_FOUND, () -> menu.setPromotionalPrices(UUID.randomUUID(), BigDecimal.ONE, null));
    }

    @Test
    @DisplayName("A clearance offering is fixed stock at clearance prices, allowed on a published menu")
    void addsClearanceOffering() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        menu.addStockOffering(MONDAY, dish("Panqueca"), 5, 5);
        menu.publish();

        MenuOffering clearance = menu.addClearanceOffering(SUNDAY, dish("Nhoque"), 3, 0,
                new BigDecimal("12"), new BigDecimal("15"));

        assertTrue(clearance.isClearance());
        assertEquals(SaleMode.STOCK, clearance.getSaleMode());
        assertEquals(3, clearance.getSmallQuantity());
        assertEquals(new BigDecimal("12.00"), clearance.priceFor(MealSize.SMALL));
        assertEquals(new BigDecimal("15.00"), clearance.priceFor(MealSize.LARGE));
        assertRule(MenuRule.INVALID_STOCK_QUANTITIES, () -> menu.addClearanceOffering(SUNDAY, dish("Picadinho"), 0, 0,
                BigDecimal.TEN, BigDecimal.TEN));
        assertRule(MenuRule.DATE_OUTSIDE_WEEK, () -> menu.addClearanceOffering(SUNDAY.plusDays(1), dish("Picadinho"),
                1, 1, BigDecimal.TEN, BigDecimal.TEN));
    }

    @Test
    @DisplayName("Stock can only be lowered, never below zero, and only on stock offerings")
    void reducesStock() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        MenuOffering stock = menu.addStockOffering(MONDAY, dish("Nhoque"), 5, 5);
        MenuOffering preOrder = menu.addPreOrderOffering(WEDNESDAY, dish("Panqueca"), TUESDAY_NIGHT);

        stock.reduceStockTo(2, 0);

        assertEquals(2, stock.getSmallQuantity());
        assertEquals(0, stock.getLargeQuantity());
        assertRule(MenuRule.CLEARANCE_INVALID_QUANTITY, () -> stock.reduceStockTo(3, 0));
        assertRule(MenuRule.CLEARANCE_INVALID_QUANTITY, () -> stock.reduceStockTo(-1, 0));
        assertRule(MenuRule.NOT_STOCK_OFFERING, () -> preOrder.reduceStockTo(0, 0));
    }
}
