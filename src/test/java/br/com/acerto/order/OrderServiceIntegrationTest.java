package br.com.acerto.order;

import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.account.AccountEntry;
import br.com.acerto.account.AccountRule;
import br.com.acerto.account.AccountRuleException;
import br.com.acerto.account.AccountStatement;
import br.com.acerto.account.ClientAccount;
import br.com.acerto.account.EntryType;
import br.com.acerto.account.PaymentMethod;
import br.com.acerto.client.ClientService;
import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.DishService;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.WeeklyMenuService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs OrderService against a real PostgreSQL: stock depends on SQL sums and row locks, and an
 * order must commit or roll back together with its ledger entries.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "ADMIN")
class OrderServiceIntegrationTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final LocalDate TUESDAY = MONDAY.plusDays(1);

    @Autowired
    private OrderService orderService;

    @Autowired
    private ClientService clientService;

    @Autowired
    private DishService dishService;

    @Autowired
    private WeeklyMenuService menuService;

    @Autowired
    private ClientAccount account;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID jane;
    private UUID john;
    private UUID nhoqueMonday;
    private UUID panquecaMonday;
    private UUID nhoqueTuesday;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE clients, weekly_menus, dishes CASCADE");
        jane = clientService.register("Jane Doe", "11999990000").getId();
        john = clientService.register("John Doe", "11888880000").getId();
        UUID nhoque = dishService.register("Nhoque", null, new BigDecimal("20.00"), new BigDecimal("25.00"),
                Set.of(DishOption.WITHOUT_BEANS)).getId();
        UUID panqueca = dishService.register("Panqueca", null, new BigDecimal("18.00"), new BigDecimal("22.00"),
                Set.of()).getId();
        UUID menu = menuService.createForWeekOf(MONDAY).getId();
        nhoqueMonday = menuService.addStockOffering(menu, MONDAY, nhoque, 0, 10).getId();
        panquecaMonday = menuService.addPreOrderOffering(menu, MONDAY, panqueca).getId();
        nhoqueTuesday = menuService.addStockOffering(menu, TUESDAY, nhoque, 5, 5).getId();
        menuService.publish(menu);
    }

    private static void assertRule(OrderRule expected, Executable action) {
        OrderRuleException e = assertThrows(OrderRuleException.class, action);
        assertEquals(expected, e.getRule());
    }

    private Order order(UUID client, UUID offering, MealSize size, int quantity, Settlement settlement) {
        return orderService.placeByAdmin(client, MONDAY, List.of(new OrderLine(offering, size, Set.of(), quantity)),
                settlement);
    }

    private int orderCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class);
    }

    @Test
    @DisplayName("Paying on the spot appends a charge and a payment, leaving the balance unchanged")
    void paysOnTheSpot() {
        Order order = orderService.placeByAdmin(jane, MONDAY, List.of(
                new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(DishOption.WITHOUT_BEANS), 2),
                new OrderLine(panquecaMonday, MealSize.SMALL, Set.of(), 1)), Settlement.payNow(PaymentMethod.PIX));

        assertEquals(new BigDecimal("68.00"), order.getTotal());
        assertTrue(order.isPaidOnTheSpot());
        AccountStatement statement = account.statement(jane);
        assertEquals(new BigDecimal("0.00"), statement.balance());
        assertEquals(Set.of(EntryType.CHARGE, EntryType.PAYMENT),
                Set.copyOf(statement.entries().stream().map(e -> e.getType()).toList()));
        assertTrue(statement.entries().stream().anyMatch(e -> e.getId().equals(order.getChargeEntryId())));
        assertTrue(statement.entries().stream().anyMatch(e -> e.getId().equals(order.getPaymentEntryId())));
    }

    @Test
    @DisplayName("Noting to pay later leaves the total owed on the account")
    void paysLater() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 2, Settlement.payLater());

        assertFalse(order.isPaidOnTheSpot());
        assertEquals(new BigDecimal("50.00"), account.balance(jane));
    }

    @Test
    @DisplayName("Stock is shared across orders and a refused order leaves no trace")
    void enforcesStockAcrossOrders() {
        order(jane, nhoqueMonday, MealSize.LARGE, 8, Settlement.payLater());

        OrderRuleException e = assertThrows(OrderRuleException.class,
                () -> order(john, nhoqueMonday, MealSize.LARGE, 3, Settlement.payLater()));

        assertEquals(OrderRule.OUT_OF_STOCK, e.getRule());
        assertEquals("Não há marmitas suficientes: Nhoque G (restam 2)", e.getUserMessage());
        assertEquals(1, orderCount());
        assertEquals(new BigDecimal("0.00"), account.balance(john));

        order(john, nhoqueMonday, MealSize.LARGE, 2, Settlement.payLater());
        assertEquals(2, orderCount());
    }

    @Test
    @DisplayName("Counts every line of the same size in one order against the stock")
    void sumsLinesOfTheSameOrder() {
        assertRule(OrderRule.OUT_OF_STOCK, () -> orderService.placeByAdmin(jane, MONDAY, List.of(
                new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(), 6),
                new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(DishOption.WITHOUT_BEANS), 5)),
                Settlement.payLater()));
    }

    @Test
    @DisplayName("A size with zero stock cannot be ordered; pre-orders have no limit")
    void zeroStockAndPreOrders() {
        assertRule(OrderRule.OUT_OF_STOCK, () -> order(jane, nhoqueMonday, MealSize.SMALL, 1, Settlement.payLater()));

        Order big = order(jane, panquecaMonday, MealSize.LARGE, 40, Settlement.payLater());
        assertEquals(40, big.getItems().getFirst().getQuantity());
    }

    @Test
    @DisplayName("Two concurrent orders for the last meal: exactly one succeeds")
    void lockPreventsOverselling() throws Exception {
        order(jane, nhoqueMonday, MealSize.LARGE, 9, Settlement.payLater());
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> lastMeal = () -> {
            start.await();
            try {
                order(john, nhoqueMonday, MealSize.LARGE, 1, Settlement.payLater());
                return true;
            } catch (OrderRuleException e) {
                return false;
            }
        };
        // The security context is per thread: carry the test's admin over to the pool.
        ExecutorService pool = new DelegatingSecurityContextExecutorService(Executors.newFixedThreadPool(2));
        try {
            List<Future<Boolean>> results = new ArrayList<>(List.of(pool.submit(lastMeal), pool.submit(lastMeal)));
            start.countDown();
            long successes = 0;
            for (Future<Boolean> result : results) {
                if (result.get(30, TimeUnit.SECONDS)) {
                    successes++;
                }
            }
            assertEquals(1, successes);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(new BigDecimal("25.00"), account.balance(john));
        assertEquals(0, orderService.availabilityOn(MONDAY).getFirst().remainingLarge());
    }

    @Test
    @DisplayName("Rejects an inactive client, an empty order and an unknown offering")
    void rejectsInvalidRequests() {
        clientService.deactivate(john);

        assertRule(OrderRule.CLIENT_INACTIVE, () -> order(john, nhoqueMonday, MealSize.LARGE, 1, Settlement.payLater()));
        assertRule(OrderRule.EMPTY_ORDER,
                () -> orderService.placeByAdmin(jane, MONDAY, List.of(), Settlement.payLater()));
        assertRule(OrderRule.OFFERING_NOT_FOUND,
                () -> order(jane, UUID.randomUUID(), MealSize.LARGE, 1, Settlement.payLater()));
        assertEquals(0, orderCount());
    }

    @Test
    @DisplayName("Rejects items from another day and offerings of a draft menu")
    void rejectsWrongDayAndDraftMenu() {
        assertRule(OrderRule.OFFERING_NOT_ON_DATE,
                () -> order(jane, nhoqueTuesday, MealSize.LARGE, 1, Settlement.payLater()));

        UUID draft = menuService.createForWeekOf(MONDAY.plusWeeks(1)).getId();
        UUID draftOffering = menuService.addStockOffering(draft, MONDAY.plusWeeks(1),
                dishService.listActive().getFirst().getId(), 5, 5).getId();
        assertRule(OrderRule.MENU_NOT_PUBLISHED, () -> orderService.placeByAdmin(jane, MONDAY.plusWeeks(1),
                List.of(new OrderLine(draftOffering, MealSize.LARGE, Set.of(), 1)), Settlement.payLater()));
    }

    @Test
    @DisplayName("Shows the day's orderable offerings with what is left of each size")
    void showsAvailability() {
        order(jane, nhoqueMonday, MealSize.LARGE, 3, Settlement.payLater());

        List<OfferingAvailability> monday = orderService.availabilityOn(MONDAY);

        assertEquals(List.of("Nhoque", "Panqueca"),
                monday.stream().map(a -> a.offering().getDish().getName()).toList());
        assertEquals(0L, monday.get(0).remainingSmall());
        assertEquals(7L, monday.get(0).remainingLarge());
        assertNull(monday.get(1).remainingLarge());
        assertTrue(orderService.availabilityOn(MONDAY.minusDays(1)).isEmpty());
    }

    @Test
    @DisplayName("Reads the options of each dish of the day outside the transaction, for the order form")
    void showsAvailabilityWithOptions() {
        assertEquals(List.of(Set.of(DishOption.WITHOUT_BEANS), Set.of()),
                orderService.availabilityOn(MONDAY).stream().map(a -> a.offering().getDish().getOptions()).toList());
    }

    @Test
    @DisplayName("Lists the day's orders with items and options readable outside the transaction")
    void listsOrdersOfADay() {
        orderService.placeByAdmin(jane, MONDAY, List.of(
                new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(DishOption.WITHOUT_BEANS), 1)), Settlement.payLater());
        order(john, panquecaMonday, MealSize.SMALL, 2, Settlement.payNow(PaymentMethod.CASH));

        List<Order> orders = orderService.listOn(MONDAY);

        assertEquals(List.of(jane, john), orders.stream().map(Order::getClientId).toList());
        assertEquals(Set.of(DishOption.WITHOUT_BEANS), orders.get(0).getItems().getFirst().getOptions());
        assertEquals(new BigDecimal("36.00"), orders.get(1).getTotal());
        assertTrue(orderService.listOn(TUESDAY).isEmpty());
    }

    @Test
    @DisplayName("The database refuses to update or delete orders and their items")
    void databaseKeepsOrdersImmutable() {
        UUID id = order(jane, nhoqueMonday, MealSize.LARGE, 1, Settlement.payLater()).getId();

        assertThrows(DataAccessException.class,
                () -> jdbc.update("UPDATE orders SET delivery_date = delivery_date + 1 WHERE id = ?", id));
        assertThrows(DataAccessException.class,
                () -> jdbc.update("UPDATE order_items SET quantity = 99 WHERE order_id = ?", id));
        assertThrows(DataAccessException.class, () -> jdbc.update("DELETE FROM orders WHERE id = ?", id));
    }

    @Test
    @DisplayName("Cancelling an order paid on the spot reverses only the charge: the payment becomes credit")
    void cancelsPaidOrder() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 2, Settlement.payNow(PaymentMethod.PIX));

        OrderCancellation cancellation = orderService.cancel(order.getId(), "Cliente viajou");

        AccountStatement statement = account.statement(jane);
        assertEquals(new BigDecimal("-50.00"), statement.balance());
        assertEquals(3, statement.entries().size());
        AccountEntry reversal = statement.entries().stream()
                .filter(e -> e.getType() == EntryType.REVERSAL).findFirst().orElseThrow();
        assertEquals(cancellation.getChargeReversalId(), reversal.getId());
        assertEquals(order.getChargeEntryId(), reversal.getReversesEntryId());
        assertEquals("Pedido cancelado: Cliente viajou", reversal.getDescription());
    }

    @Test
    @DisplayName("The credit left by a cancellation pays the next order")
    void creditPaysNextOrder() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 2, Settlement.payNow(PaymentMethod.PIX));
        orderService.cancel(order.getId(), "Cliente viajou");

        order(jane, nhoqueMonday, MealSize.LARGE, 1, Settlement.payLater());

        assertEquals(new BigDecimal("-25.00"), account.balance(jane));
    }

    @Test
    @DisplayName("Cancelling an order noted on the account removes the debt")
    void cancelsUnpaidOrder() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 2, Settlement.payLater());

        OrderCancellation cancellation = orderService.cancel(order.getId(), "Pediu errado");

        assertNotNull(cancellation.getChargeReversalId());
        assertEquals(new BigDecimal("0.00"), account.balance(jane));
    }

    @Test
    @DisplayName("Cancelling frees the stock for other orders")
    void cancellingFreesStock() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 10, Settlement.payLater());
        assertRule(OrderRule.OUT_OF_STOCK, () -> order(john, nhoqueMonday, MealSize.LARGE, 1, Settlement.payLater()));

        orderService.cancel(order.getId(), "Desistiu");

        assertEquals(10L, orderService.availabilityOn(MONDAY).getFirst().remainingLarge());
        order(john, nhoqueMonday, MealSize.LARGE, 10, Settlement.payLater());
    }

    @Test
    @DisplayName("The database refuses new cancellations that reverse a payment or keep the charge")
    void databaseKeepsPaymentOnCancellation() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 2, Settlement.payNow(PaymentMethod.PIX));

        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO order_cancellations (id, order_id, reason, cancelled_at) VALUES (?, ?, 'x', LOCALTIMESTAMP)",
                UUID.randomUUID(), order.getId()));
        AccountEntry chargeReversal = account.reverse(jane, order.getChargeEntryId(), "Pedido cancelado");
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO order_cancellations (id, order_id, reason, cancelled_at, charge_reversal_id, payment_reversal_id) "
                        + "VALUES (?, ?, 'x', LOCALTIMESTAMP, ?, ?)",
                UUID.randomUUID(), order.getId(), chargeReversal.getId(), chargeReversal.getId()));
    }

    @Test
    @DisplayName("Rejects cancelling twice, a missing reason, and an unknown order, writing nothing")
    void rejectsInvalidCancellations() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 2, Settlement.payLater());

        assertRule(OrderRule.CANCELLATION_REASON_REQUIRED, () -> orderService.cancel(order.getId(), "  "));
        assertEquals(1, account.statement(jane).entries().size());

        orderService.cancel(order.getId(), "Primeira vez");
        assertRule(OrderRule.ALREADY_CANCELLED, () -> orderService.cancel(order.getId(), "De novo"));
        assertEquals(2, account.statement(jane).entries().size());

        assertThrows(OrderNotFoundException.class, () -> orderService.cancel(UUID.randomUUID(), "Erro"));
    }

    @Test
    @DisplayName("Finds the cancellations of a set of orders and loads one order with its items")
    void findsCancellationsAndOrder() {
        Order kept = order(jane, nhoqueMonday, MealSize.LARGE, 1, Settlement.payLater());
        Order cancelled = order(john, nhoqueMonday, MealSize.LARGE, 1, Settlement.payLater());
        orderService.cancel(cancelled.getId(), "Desistiu");

        var cancellations = orderService.cancellationsOf(List.of(kept.getId(), cancelled.getId()));

        assertEquals(Set.of(cancelled.getId()), cancellations.keySet());
        assertEquals("Desistiu", cancellations.get(cancelled.getId()).getReason());
        assertEquals(1, orderService.get(kept.getId()).getItems().size());
        assertThrows(OrderNotFoundException.class, () -> orderService.get(UUID.randomUUID()));
    }

    @Test
    @DisplayName("The database refuses to update or delete a cancellation")
    void databaseKeepsCancellationsImmutable() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 1, Settlement.payLater());
        UUID id = orderService.cancel(order.getId(), "Erro").getId();

        assertThrows(DataAccessException.class,
                () -> jdbc.update("UPDATE order_cancellations SET reason = 'x' WHERE id = ?", id));
        assertThrows(DataAccessException.class,
                () -> jdbc.update("DELETE FROM order_cancellations WHERE id = ?", id));
    }

    @Test
    @DisplayName("A partial courtesy on an order keeps it active and lowers what the client owes")
    void partialOrderDiscount() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 2, Settlement.payLater());

        OrderDiscount discount = orderService.grantDiscount(order.getId(), new BigDecimal("10"), "Ajudou na entrega");

        assertEquals(new BigDecimal("10.00"), discount.getAmount());
        assertEquals(new BigDecimal("40.00"), account.balance(jane));
        assertTrue(orderService.cancellationsOf(List.of(order.getId())).isEmpty());
        assertTrue(account.statement(jane).entries().stream().anyMatch(e ->
                e.getType() == EntryType.DISCOUNT && e.getDescription().equals("Pedido de 21/12/2026: Ajudou na entrega")));
        assertEquals(List.of(discount.getId()),
                orderService.discountsOf(List.of(order.getId())).get(order.getId()).stream().map(OrderDiscount::getId).toList());
    }

    @Test
    @DisplayName("Discounts on an order add up to at most its total")
    void orderDiscountLimitedToTotal() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 2, Settlement.payLater());
        orderService.grantDiscount(order.getId(), new BigDecimal("30"), "Parte");

        assertRule(OrderRule.DISCOUNT_EXCEEDS_ORDER,
                () -> orderService.grantDiscount(order.getId(), new BigDecimal("20.01"), "Demais"));

        orderService.grantDiscount(order.getId(), new BigDecimal("20"), "Resto");
        assertEquals(new BigDecimal("0.00"), account.balance(jane));
    }

    @Test
    @DisplayName("A discount on an order already paid would create credit, so it is refused")
    void orderDiscountLimitedToDebt() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 2, Settlement.payNow(PaymentMethod.PIX));

        AccountRuleException e = assertThrows(AccountRuleException.class,
                () -> orderService.grantDiscount(order.getId(), new BigDecimal("10"), "Cortesia"));
        assertEquals(AccountRule.DISCOUNT_EXCEEDS_DEBT, e.getRule());
        assertEquals(new BigDecimal("0.00"), account.balance(jane));
    }

    @Test
    @DisplayName("Cancelling an order also reverses its discounts, leaving no undue credit")
    void cancellingReversesDiscounts() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 2, Settlement.payLater());
        orderService.grantDiscount(order.getId(), new BigDecimal("50"), "Cortesia integral");

        orderService.cancel(order.getId(), "Não vai buscar");

        assertEquals(new BigDecimal("0.00"), account.balance(jane));
        assertEquals(new BigDecimal("0.00"), account.statement(jane).totalDiscounts());
    }

    @Test
    @DisplayName("Refuses a discount on a cancelled order or without a reason")
    void rejectsInvalidOrderDiscounts() {
        Order order = order(jane, nhoqueMonday, MealSize.LARGE, 2, Settlement.payLater());

        assertRule(OrderRule.CANCELLATION_REASON_REQUIRED,
                () -> orderService.grantDiscount(order.getId(), BigDecimal.TEN, " "));

        orderService.cancel(order.getId(), "Desistiu");
        assertRule(OrderRule.ORDER_CANCELLED, () -> orderService.grantDiscount(order.getId(), BigDecimal.TEN, "Tarde"));
    }

    @Test
    @DisplayName("A promotion set on a published menu applies to new orders only")
    void promotionAppliesToNewOrders() {
        Order before = order(jane, nhoqueMonday, MealSize.LARGE, 1, Settlement.payLater());
        UUID menuId = menuService.list().getFirst().getId();

        menuService.setPromotionalPrices(menuId, nhoqueMonday, null, new BigDecimal("15.00"));
        Order after = order(john, nhoqueMonday, MealSize.LARGE, 1, Settlement.payLater());

        assertEquals(new BigDecimal("25.00"), before.getTotal());
        assertEquals(new BigDecimal("15.00"), after.getTotal());
        OrderItem promo = orderService.get(after.getId()).getItems().getFirst();
        assertEquals(new BigDecimal("25.00"), promo.getListPrice());
        assertEquals(new BigDecimal("15.00"), account.balance(john));
        assertNull(orderService.get(before.getId()).getItems().getFirst().getListPrice());
    }
}
