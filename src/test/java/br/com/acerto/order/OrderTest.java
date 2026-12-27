package br.com.acerto.order;

import br.com.acerto.menu.Dish;
import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.WeeklyMenu;
import org.junit.jupiter.api.BeforeEach;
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

class OrderTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final LocalDate TUESDAY = MONDAY.plusDays(1);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 19, 10, 0);
    private static final UUID CLIENT = UUID.randomUUID();
    private static final UUID CHARGE = UUID.randomUUID();

    private Dish nhoque;
    private MenuOffering mondayNhoque;
    private MenuOffering mondayPanqueca;
    private MenuOffering tuesdayNhoque;

    private static Dish dish(String name, String small, String large, Set<DishOption> options) {
        Dish dish = Dish.create(name, null, new BigDecimal(small), new BigDecimal(large), options);
        ReflectionTestUtils.setField(dish, "id", UUID.randomUUID());
        return dish;
    }

    private static void assertRule(OrderRule expected, Executable action) {
        OrderRuleException e = assertThrows(OrderRuleException.class, action);
        assertEquals(expected, e.getRule());
    }

    @BeforeEach
    void publishedMenu() {
        nhoque = dish("Nhoque", "20", "25.50", Set.of(DishOption.WITHOUT_BEANS, DishOption.PROTEIN_ONLY));
        Dish panqueca = dish("Panqueca", "18", "22", Set.of());
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        mondayNhoque = menu.addStockOffering(MONDAY, nhoque, 10, 10);
        mondayPanqueca = menu.addStockOffering(MONDAY, panqueca, 10, 10);
        tuesdayNhoque = menu.addStockOffering(TUESDAY, nhoque, 10, 10);
        menu.publish();
    }

    @Test
    @DisplayName("An item snapshots the dish name and the price of its size")
    void itemSnapshotsNameAndPrice() {
        OrderItem item = OrderItem.of(mondayNhoque, MealSize.LARGE, Set.of(DishOption.WITHOUT_BEANS), 2);

        assertEquals("Nhoque", item.getDishName());
        assertEquals(MealSize.LARGE, item.getSize());
        assertEquals(new BigDecimal("25.50"), item.getUnitPrice());
        assertEquals(new BigDecimal("51.00"), item.getSubtotal());
        assertEquals(Set.of(DishOption.WITHOUT_BEANS), item.getOptions());
    }

    @Test
    @DisplayName("Changing the dish later does not change an item already created")
    void snapshotSurvivesDishChange() {
        OrderItem item = OrderItem.of(mondayNhoque, MealSize.SMALL, null, 1);

        nhoque.update("Nhoque de batata", null, new BigDecimal("30"), new BigDecimal("35"), Set.of(), List.of());

        assertEquals("Nhoque", item.getDishName());
        assertEquals(new BigDecimal("20.00"), item.getUnitPrice());
    }

    @Test
    @DisplayName("Rejects an item from a menu that is not published")
    void rejectsDraftMenu() {
        WeeklyMenu draft = WeeklyMenu.startingOn(MONDAY.plusWeeks(1));
        MenuOffering offering = draft.addStockOffering(MONDAY.plusWeeks(1), nhoque, 5, 5);

        assertRule(OrderRule.MENU_NOT_PUBLISHED, () -> OrderItem.of(offering, MealSize.SMALL, Set.of(), 1));
    }

    @Test
    @DisplayName("Rejects a quantity below 1 or above the limit")
    void rejectsInvalidQuantity() {
        assertRule(OrderRule.INVALID_QUANTITY, () -> OrderItem.of(mondayNhoque, MealSize.SMALL, Set.of(), 0));
        assertRule(OrderRule.INVALID_QUANTITY,
                () -> OrderItem.of(mondayNhoque, MealSize.SMALL, Set.of(), OrderItem.MAX_QUANTITY + 1));
        assertEquals(OrderItem.MAX_QUANTITY,
                OrderItem.of(mondayNhoque, MealSize.SMALL, Set.of(), OrderItem.MAX_QUANTITY).getQuantity());
    }

    @Test
    @DisplayName("Rejects a modifier the dish does not allow")
    void rejectsOptionNotAllowed() {
        assertRule(OrderRule.OPTION_NOT_ALLOWED,
                () -> OrderItem.of(mondayPanqueca, MealSize.SMALL, Set.of(DishOption.WITHOUT_BEANS), 1));
    }

    @Test
    @DisplayName("Rejects \"só prato principal\" together with \"sem feijão\"")
    void rejectsConflictingOptions() {
        assertRule(OrderRule.CONFLICTING_OPTIONS, () -> OrderItem.of(mondayNhoque, MealSize.SMALL,
                Set.of(DishOption.PROTEIN_ONLY, DishOption.WITHOUT_BEANS), 1));
    }

    @Test
    @DisplayName("Places an order with several items, summing the total")
    void placesOrder() {
        List<OrderItem> items = List.of(
                OrderItem.of(mondayNhoque, MealSize.LARGE, Set.of(), 2),
                OrderItem.of(mondayPanqueca, MealSize.SMALL, Set.of(), 1));
        UUID payment = UUID.randomUUID();

        Order order = Order.place(CLIENT, MONDAY, items, CHARGE, payment, OrderActor.ADMIN, NOW);

        assertEquals(CLIENT, order.getClientId());
        assertEquals(MONDAY, order.getDeliveryDate());
        assertEquals(NOW, order.getPlacedAt());
        assertEquals(2, order.getItems().size());
        assertEquals(new BigDecimal("69.00"), order.getTotal());
        assertEquals(CHARGE, order.getChargeEntryId());
        assertTrue(order.isPaidOnTheSpot());
    }

    @Test
    @DisplayName("An order noted to pay later has no payment entry")
    void placesOrderToPayLater() {
        Order order = Order.place(CLIENT, MONDAY, List.of(OrderItem.of(mondayNhoque, MealSize.SMALL, Set.of(), 1)),
                CHARGE, null, OrderActor.ADMIN, NOW);

        assertFalse(order.isPaidOnTheSpot());
        assertNull(order.getPaymentEntryId());
    }

    @Test
    @DisplayName("Rejects an empty order")
    void rejectsEmptyOrder() {
        assertRule(OrderRule.EMPTY_ORDER,
                () -> Order.place(CLIENT, MONDAY, List.of(), CHARGE, null, OrderActor.ADMIN, NOW));
        assertRule(OrderRule.EMPTY_ORDER, () -> Order.checkItems(MONDAY, null));
    }

    @Test
    @DisplayName("Rejects items from a different day than the order")
    void rejectsItemsFromAnotherDay() {
        List<OrderItem> items = List.of(
                OrderItem.of(mondayNhoque, MealSize.SMALL, Set.of(), 1),
                OrderItem.of(tuesdayNhoque, MealSize.SMALL, Set.of(), 1));

        assertRule(OrderRule.OFFERING_NOT_ON_DATE,
                () -> Order.place(CLIENT, MONDAY, items, CHARGE, null, OrderActor.ADMIN, NOW));
    }

    @Test
    @DisplayName("Requires a client, a date and the charge entry")
    void requiresLedgerLink() {
        List<OrderItem> items = List.of(OrderItem.of(mondayNhoque, MealSize.SMALL, Set.of(), 1));

        assertThrows(IllegalArgumentException.class,
                () -> Order.place(CLIENT, MONDAY, items, null, null, OrderActor.ADMIN, NOW));
        assertThrows(IllegalArgumentException.class,
                () -> Order.place(null, MONDAY, items, CHARGE, null, OrderActor.ADMIN, NOW));
        assertThrows(IllegalArgumentException.class,
                () -> Order.place(CLIENT, MONDAY, items, CHARGE, null, null, NOW));
    }

    @Test
    @DisplayName("Does not expose items or options for outside modification")
    void isUnmodifiable() {
        OrderItem item = OrderItem.of(mondayNhoque, MealSize.SMALL, Set.of(DishOption.WITHOUT_BEANS), 1);
        Order order = Order.place(CLIENT, MONDAY, List.of(item), CHARGE, null, OrderActor.ADMIN, NOW);

        assertThrows(UnsupportedOperationException.class, () -> order.getItems().clear());
        assertThrows(UnsupportedOperationException.class, () -> item.getOptions().clear());
    }

    private Order savedOrder(UUID payment) {
        Order order = Order.place(CLIENT, MONDAY, List.of(OrderItem.of(mondayNhoque, MealSize.SMALL, Set.of(), 1)),
                CHARGE, payment, OrderActor.ADMIN, NOW);
        ReflectionTestUtils.setField(order, "id", UUID.randomUUID());
        return order;
    }

    @Test
    @DisplayName("A cancellation keeps a trimmed reason and the reversal of the charge")
    void createsCancellation() {
        Order order = savedOrder(UUID.randomUUID());
        UUID chargeReversal = UUID.randomUUID();

        OrderCancellation cancellation = OrderCancellation.of(order, "  Cliente viajou ", chargeReversal, NOW);

        assertEquals(order.getId(), cancellation.getOrderId());
        assertEquals("Cliente viajou", cancellation.getReason());
        assertEquals(chargeReversal, cancellation.getChargeReversalId());
    }

    @Test
    @DisplayName("A cancellation needs a reason within the limit and the reversal of the charge")
    void rejectsInvalidCancellation() {
        Order unpaid = savedOrder(null);
        UUID reversal = UUID.randomUUID();

        assertRule(OrderRule.CANCELLATION_REASON_REQUIRED, () -> OrderCancellation.of(unpaid, " ", reversal, NOW));
        assertRule(OrderRule.CANCELLATION_REASON_TOO_LONG, () -> OrderCancellation.of(unpaid,
                "a".repeat(OrderCancellation.REASON_MAX_LENGTH + 1), reversal, NOW));
        assertThrows(IllegalArgumentException.class, () -> OrderCancellation.of(unpaid, "Erro", null, NOW));
    }

    @Test
    @DisplayName("A pickup is confirmed from the delivery day on, recording who confirmed")
    void confirmsPickup() {
        Order order = savedOrder(null);

        assertRule(OrderRule.PICKUP_BEFORE_DELIVERY_DAY,
                () -> OrderPickup.of(order, OrderActor.CLIENT, MONDAY.minusDays(1).atTime(23, 59)));
        OrderPickup pickup = OrderPickup.of(order, OrderActor.CLIENT, MONDAY.atTime(12, 0));

        assertEquals(order.getId(), pickup.getOrderId());
        assertEquals(OrderActor.CLIENT, pickup.getConfirmedBy());
        assertEquals(MONDAY.atTime(12, 0), pickup.getConfirmedAt());
    }

    @Test
    @DisplayName("A cancellation records who cancelled, the admin by default")
    void recordsWhoCancelled() {
        Order order = savedOrder(null);

        assertEquals(OrderActor.ADMIN, OrderCancellation.of(order, "Erro", UUID.randomUUID(), NOW).getCancelledBy());
        assertEquals(OrderActor.CLIENT,
                OrderCancellation.of(order, "Desisti", UUID.randomUUID(), OrderActor.CLIENT, NOW).getCancelledBy());
    }

    @Test
    @DisplayName("An item sold at a promotional price keeps both the charged and the full price")
    void itemSnapshotsPromotionalPrice() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY.plusWeeks(1));
        MenuOffering offering = menu.addStockOffering(MONDAY.plusWeeks(1), nhoque, 5, 5);
        UUID id = UUID.randomUUID();
        ReflectionTestUtils.setField(offering, "id", id);
        menu.publish();
        menu.setPromotionalPrices(id, null, new BigDecimal("15"));

        OrderItem promo = OrderItem.of(offering, MealSize.LARGE, Set.of(), 2);
        OrderItem regular = OrderItem.of(offering, MealSize.SMALL, Set.of(), 1);

        assertTrue(promo.isPromotional());
        assertEquals(new BigDecimal("15.00"), promo.getUnitPrice());
        assertEquals(new BigDecimal("25.50"), promo.getListPrice());
        assertEquals(new BigDecimal("30.00"), promo.getSubtotal());
        assertFalse(regular.isPromotional());
        assertNull(regular.getListPrice());
    }
}
