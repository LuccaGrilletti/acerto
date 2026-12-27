package br.com.acerto.order;

import br.com.acerto.MutableClock;
import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.account.ClientAccount;
import br.com.acerto.account.PaymentMethod;
import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.auth.Role;
import br.com.acerto.client.ClientService;
import br.com.acerto.menu.DishService;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.WeeklyMenuService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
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
 * Customers placing their own orders (ADR-0013): the menu they see, the review, the ordering
 * window of each sale mode, the debt limit, prices changed since the review and ownership. Uses the defaults of application.yaml: stock closes at 20:00 of its day,
 * pre-orders at 23:59 of the day before, the debt limit is R$ 300.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, ClientOrderPlacementIntegrationTest.Clocks.class})
class ClientOrderPlacementIntegrationTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final LocalDate TUESDAY = MONDAY.plusDays(1);

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(MONDAY.minusDays(2).atTime(10, 0), ZoneId.of("America/Sao_Paulo"));
        }
    }

    @Autowired
    private ClientOrders clientOrders;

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
    private MutableClock clock;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID jane;
    private UUID john;
    /** Stock, G only (10), R$ 25.00. */
    private UUID nhoqueMonday;
    /** Stock, G only (10), R$ 22.00. */
    private UUID panquecaMonday;
    /** Pre-order, R$ 30.00 for G; closes Monday 23:59. */
    private UUID lasanhaTuesday;
    private UUID menu;
    /** The G price of each offering, which a customer would have seen when reviewing. */
    private Map<UUID, BigDecimal> largePrices;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE clients, weekly_menus, dishes CASCADE");
        clock.set(MONDAY.minusDays(2).atTime(10, 0));
        asAdmin();
        jane = clientService.register("Jane Doe", "11999990000").getId();
        john = clientService.register("John Doe", "11888880000").getId();
        UUID nhoque = dishService.register("Nhoque", null, new BigDecimal("20.00"), new BigDecimal("25.00"),
                Set.of()).getId();
        UUID panqueca = dishService.register("Panqueca", null, new BigDecimal("18.00"), new BigDecimal("22.00"),
                Set.of()).getId();
        UUID lasanha = dishService.register("Lasanha", null, new BigDecimal("24.00"), new BigDecimal("30.00"),
                Set.of()).getId();
        menu = menuService.createForWeekOf(MONDAY).getId();
        nhoqueMonday = menuService.addStockOffering(menu, MONDAY, nhoque, 0, 10).getId();
        panquecaMonday = menuService.addStockOffering(menu, MONDAY, panqueca, 0, 10).getId();
        lasanhaTuesday = menuService.addPreOrderOffering(menu, TUESDAY, lasanha).getId();
        menuService.publish(menu);
        largePrices = Map.of(nhoqueMonday, new BigDecimal("25.00"), panquecaMonday, new BigDecimal("22.00"),
                lasanhaTuesday, new BigDecimal("30.00"));
    }

    @AfterEach
    void logout() {
        TestSecurityContextHolder.clearContext();
    }

    private static void asAdmin() {
        TestSecurityContextHolder.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("admin", null,
                List.of(new SimpleGrantedAuthority(Role.ADMIN.authority()))));
    }

    private static void asClient(UUID clientId) {
        AuthenticatedUser user = new AuthenticatedUser(UUID.randomUUID(), clientId, "c@example.com", Role.CLIENT,
                true, null);
        TestSecurityContextHolder.setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
    }

    /** Places G meals of one offering, as reviewed at the offering's current price. */
    private Order place(UUID client, LocalDate day, UUID offering, int quantity) {
        BigDecimal reviewed = largePrices.getOrDefault(offering, BigDecimal.ZERO).multiply(BigDecimal.valueOf(quantity));
        return clientOrders.place(client, day, List.of(new OrderLine(offering, MealSize.LARGE, Set.of(), quantity)),
                reviewed);
    }

    private BigDecimal balanceOf(UUID client) {
        asAdmin();
        return account.balance(client);
    }

    private int orderCount() {
        return jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class);
    }

    private static void assertRule(OrderRule expected, Executable action) {
        OrderRuleException e = assertThrows(OrderRuleException.class, action);
        assertEquals(expected, e.getRule());
    }

    @Test
    @DisplayName("A customer's order is noted on the account, recorded as placed by the customer")
    void placesPayLaterOrder() {
        asClient(jane);

        Order order = place(jane, MONDAY, nhoqueMonday, 2);

        assertFalse(order.isPaidOnTheSpot());
        assertEquals(new BigDecimal("50.00"), order.getTotal());
        assertEquals(new BigDecimal("50.00"), balanceOf(jane));
        assertEquals(OrderActor.CLIENT, orderService.get(order.getId()).getPlacedBy());
        assertEquals(8L, orderService.availabilityOn(MONDAY).stream()
                .filter(a -> a.offering().getId().equals(nhoqueMonday)).findFirst().orElseThrow().remainingLarge());
    }

    @Test
    @DisplayName("Orders placed by the admin are recorded as placed by the admin")
    void adminOrdersArePlacedByAdmin() {
        Order order = orderService.placeByAdmin(jane, MONDAY,
                List.of(new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(), 1)), Settlement.payLater());

        assertEquals(OrderActor.ADMIN, orderService.get(order.getId()).getPlacedBy());
    }

    @Test
    @DisplayName("Stock takes customer orders on its own day until 20:00, then closes")
    void stockClosesAtCutoff() {
        asClient(jane);
        clock.set(MONDAY.atTime(19, 59));
        place(jane, MONDAY, nhoqueMonday, 1);

        clock.set(MONDAY.atTime(20, 0));
        OrderRuleException e = assertThrows(OrderRuleException.class, () -> place(jane, MONDAY, nhoqueMonday, 1));
        assertEquals(OrderRule.ORDERING_CLOSED, e.getRule());
        assertTrue(e.getUserMessage().contains("Nhoque"));
        assertEquals(1, orderCount());
    }

    @Test
    @DisplayName("A past day cannot be ordered by the customer, even with stock left")
    void pastDayIsClosed() {
        asClient(jane);
        clock.set(TUESDAY.atTime(8, 0));

        assertRule(OrderRule.ORDERING_CLOSED, () -> place(jane, MONDAY, nhoqueMonday, 1));
    }

    @Test
    @DisplayName("A pre-order closes at its stored deadline, the day before, not at the stock cutoff")
    void preOrderClosesAtItsDeadline() {
        asClient(jane);
        clock.set(MONDAY.atTime(23, 58));
        place(jane, TUESDAY, lasanhaTuesday, 1);

        clock.set(MONDAY.atTime(23, 59));
        assertRule(OrderRule.ORDERING_CLOSED, () -> place(jane, TUESDAY, lasanhaTuesday, 1));
        assertEquals(1, orderCount());
    }

    @Test
    @DisplayName("The stock limit still applies to customers")
    void stockLimitApplies() {
        asClient(jane);

        assertRule(OrderRule.OUT_OF_STOCK, () -> place(jane, MONDAY, panquecaMonday, 11));
    }

    @Test
    @DisplayName("The debt limit may be reached but not passed; a payment makes room again")
    void debtLimit() {
        account.adjust(jane, new BigDecimal("250.00"), "Saldo anterior");
        asClient(jane);

        place(jane, MONDAY, nhoqueMonday, 2);
        OrderRuleException e = assertThrows(OrderRuleException.class, () -> place(jane, MONDAY, panquecaMonday, 1));
        assertEquals(OrderRule.DEBT_LIMIT_EXCEEDED, e.getRule());
        assertTrue(e.getUserMessage().contains("300,00"), e.getUserMessage());
        assertEquals(new BigDecimal("300.00"), balanceOf(jane));

        account.receivePayment(jane, new BigDecimal("22.00"), PaymentMethod.PIX, MONDAY.minusDays(2), "Pix");
        asClient(jane);
        place(jane, MONDAY, panquecaMonday, 1);
        assertEquals(new BigDecimal("300.00"), balanceOf(jane));
    }

    @Test
    @DisplayName("Credit counts in the customer's favour")
    void creditCounts() {
        account.receivePayment(jane, new BigDecimal("100.00"), PaymentMethod.PIX, MONDAY.minusDays(2), "Adiantado");
        asClient(jane);

        // R$ 382.00 alone would pass the limit; with R$ 100.00 of credit the balance ends at R$ 282.00.
        clientOrders.place(jane, MONDAY, List.of(
                new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(), 10),
                new OrderLine(panquecaMonday, MealSize.LARGE, Set.of(), 6)), new BigDecimal("382.00"));

        assertEquals(new BigDecimal("282.00"), balanceOf(jane));
    }

    @Test
    @DisplayName("Two concurrent orders that together pass the debt limit: exactly one succeeds")
    void lockPreventsPassingTheLimit() throws Exception {
        account.adjust(jane, new BigDecimal("260.00"), "Saldo anterior");
        asClient(jane);
        CountDownLatch start = new CountDownLatch(1);
        // Different offerings, so only the client's row lock can serialize them.
        Callable<Boolean> nhoque = attempt(start, nhoqueMonday);
        Callable<Boolean> panqueca = attempt(start, panquecaMonday);
        // The security context is per thread: carry the test's customer over to the pool.
        ExecutorService pool = new DelegatingSecurityContextExecutorService(Executors.newFixedThreadPool(2));
        try {
            List<Future<Boolean>> results = List.of(pool.submit(nhoque), pool.submit(panqueca));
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
        assertEquals(1, orderCount());
    }

    private Callable<Boolean> attempt(CountDownLatch start, UUID offering) {
        return () -> {
            start.await();
            try {
                place(jane, MONDAY, offering, 1);
                return true;
            } catch (OrderRuleException e) {
                return false;
            }
        };
    }

    @Test
    @DisplayName("A customer orders only for themselves, and the admin goes through the admin's service")
    void ownership() {
        asClient(jane);
        assertThrows(AuthorizationDeniedException.class, () -> place(john, MONDAY, nhoqueMonday, 1));

        asAdmin();
        assertThrows(AuthorizationDeniedException.class, () -> place(jane, MONDAY, nhoqueMonday, 1));
        assertEquals(0, orderCount());
    }

    @Test
    @DisplayName("Rejects an inactive customer, an empty order and an unknown offering")
    void rejectsInvalidRequests() {
        clientService.deactivate(john);
        asClient(john);
        assertRule(OrderRule.CLIENT_INACTIVE, () -> place(john, MONDAY, nhoqueMonday, 1));

        asClient(jane);
        assertRule(OrderRule.EMPTY_ORDER, () -> clientOrders.place(jane, MONDAY, List.of(), BigDecimal.ZERO));
        assertRule(OrderRule.OFFERING_NOT_FOUND, () -> place(jane, MONDAY, UUID.randomUUID(), 1));
        assertEquals(0, orderCount());
    }

    @Test
    @DisplayName("A price changed since the review refuses the order; the reviewed price is charged otherwise")
    void priceChangedSinceReview() {
        asClient(jane);
        List<OrderLine> lines = List.of(new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(), 2));
        BigDecimal reviewed = clientOrders.preview(jane, MONDAY, lines).total();

        asAdmin();
        menuService.setPromotionalPrices(menu, nhoqueMonday, null, new BigDecimal("20.00"));
        asClient(jane);

        assertRule(OrderRule.PRICE_CHANGED, () -> clientOrders.place(jane, MONDAY, lines, reviewed));
        assertEquals(0, orderCount());

        BigDecimal reviewedAgain = clientOrders.preview(jane, MONDAY, lines).total();
        assertEquals(new BigDecimal("40.00"), reviewedAgain);
        assertEquals(new BigDecimal("40.00"), clientOrders.place(jane, MONDAY, lines, reviewedAgain).getTotal());
    }

    @Test
    @DisplayName("The review shows the total and the balance after the order, and records nothing")
    void previewRecordsNothing() {
        account.adjust(jane, new BigDecimal("10.00"), "Saldo anterior");
        asClient(jane);

        OrderPreview preview = clientOrders.preview(jane, MONDAY, List.of(
                new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(), 2)));

        assertEquals(new BigDecimal("50.00"), preview.total());
        assertEquals(new BigDecimal("60.00"), preview.balanceAfter());
        assertEquals(MONDAY.atTime(23, 30), preview.cancelUntil());
        assertEquals("Nhoque", preview.items().getFirst().getDishName());
        assertEquals(0, orderCount());
        assertEquals(new BigDecimal("10.00"), balanceOf(jane));
    }

    @Test
    @DisplayName("The review applies the same rules as placing")
    void previewAppliesTheRules() {
        account.adjust(jane, new BigDecimal("290.00"), "Saldo anterior");
        asClient(jane);
        assertRule(OrderRule.DEBT_LIMIT_EXCEEDED, () -> clientOrders.preview(jane, MONDAY, List.of(
                new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(), 1))));

        clock.set(MONDAY.atTime(20, 0));
        assertRule(OrderRule.ORDERING_CLOSED, () -> clientOrders.preview(jane, MONDAY, List.of(
                new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(), 1))));

        asClient(john);
        assertThrows(AuthorizationDeniedException.class, () -> clientOrders.preview(jane, MONDAY, List.of(
                new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(), 1))));
    }

    @Test
    @DisplayName("The menu shows prices, what is left and only the sizes each offering is sold in")
    void menuForADay() {
        asAdmin();
        menuService.setPromotionalPrices(menu, panquecaMonday, null, new BigDecimal("19.00"));
        asClient(john);
        place(john, MONDAY, nhoqueMonday, 3);
        asClient(jane);

        CustomerMenu monday = clientOrders.menuFor(jane, MONDAY);

        assertEquals(List.of("Nhoque", "Panqueca"),
                monday.offerings().stream().map(CustomerMenu.Offering::dishName).toList());
        CustomerMenu.Offering nhoque = monday.offerings().getFirst();
        // Registered with no P meals: sold in G only.
        assertEquals(1, nhoque.choices().size());
        CustomerMenu.Choice nhoqueG = nhoque.choices().getFirst();
        assertEquals(MealSize.LARGE, nhoqueG.size());
        assertEquals(7L, nhoqueG.remaining());
        assertEquals(new BigDecimal("25.00"), nhoqueG.price());
        assertNull(nhoqueG.listPrice());
        assertEquals(MONDAY.atTime(20, 0), nhoqueG.closesAt());
        assertTrue(nhoqueG.isAvailable());

        CustomerMenu.Choice panquecaG = monday.offerings().get(1).choices().getFirst();
        assertEquals(new BigDecimal("19.00"), panquecaG.price());
        assertEquals(new BigDecimal("22.00"), panquecaG.listPrice());

        CustomerMenu.Offering lasanha = clientOrders.menuFor(jane, TUESDAY).offerings().getFirst();
        assertEquals(List.of(MealSize.SMALL, MealSize.LARGE),
                lasanha.choices().stream().map(CustomerMenu.Choice::size).toList());
        assertNull(lasanha.choices().getFirst().remaining());
        assertEquals(MONDAY.atTime(23, 59), lasanha.choices().getFirst().closesAt());
    }

    @Test
    @DisplayName("Closed and sold-out offerings stay on the menu, marked as not available")
    void menuKeepsClosedAndSoldOut() {
        asClient(john);
        place(john, MONDAY, panquecaMonday, 10);
        asClient(jane);

        CustomerMenu.Choice panqueca = clientOrders.menuFor(jane, MONDAY).offerings().get(1).choices().getFirst();
        assertTrue(panqueca.isSoldOut());
        assertFalse(panqueca.isAvailable());

        clock.set(MONDAY.atTime(20, 0));
        CustomerMenu.Choice nhoque = clientOrders.menuFor(jane, MONDAY).offerings().getFirst().choices().getFirst();
        assertFalse(nhoque.open());
        assertFalse(nhoque.isAvailable());
        assertEquals(2, clientOrders.menuFor(jane, MONDAY).offerings().size());
    }

    private List<LocalDate> orderableDates(UUID client) {
        return clientOrders.orderableDays(client).stream().map(OrderableDay::date).toList();
    }

    @Test
    @DisplayName("Each day lists the dishes still taking orders, marking the sold out ones")
    void orderableDaysListDishes() {
        asClient(jane);
        List<OrderableDay.DayDish> monday = clientOrders.orderableDays(jane).getFirst().dishes();
        assertEquals(clientOrders.menuFor(jane, MONDAY).offerings().stream().map(CustomerMenu.Offering::dishName).toList(),
                monday.stream().map(OrderableDay.DayDish::name).toList());
        assertTrue(monday.stream().noneMatch(OrderableDay.DayDish::soldOut));

        jdbc.update("UPDATE menu_offerings SET small_quantity = 0, large_quantity = 0 "
                + "WHERE offering_date = ? AND sale_mode = 'STOCK'", MONDAY);

        assertTrue(clientOrders.orderableDays(jane).getFirst().dishes().stream()
                .allMatch(OrderableDay.DayDish::soldOut));
    }

    @Test
    @DisplayName("Lists the days that still take orders, from today on")
    void orderableDays() {
        asClient(jane);
        assertEquals(List.of(MONDAY, TUESDAY), orderableDates(jane));

        // Monday's stock closes at 20:00; Tuesday's pre-order is still open until 23:59.
        clock.set(MONDAY.atTime(20, 0));
        assertEquals(List.of(TUESDAY), orderableDates(jane));

        clock.set(MONDAY.atTime(23, 59));
        assertEquals(List.of(), orderableDates(jane));
    }

    @Test
    @DisplayName("A draft menu is not shown to customers")
    void draftMenusAreHidden() {
        asAdmin();
        UUID dish = dishService.register("Feijoada", null, new BigDecimal("20.00"), new BigDecimal("28.00"),
                Set.of()).getId();
        UUID draft = menuService.createForWeekOf(MONDAY.plusWeeks(1)).getId();
        menuService.addStockOffering(draft, MONDAY.plusWeeks(1), dish, 5, 5);
        asClient(jane);

        assertEquals(List.of(MONDAY, TUESDAY), orderableDates(jane));
        assertTrue(clientOrders.menuFor(jane, MONDAY.plusWeeks(1)).isEmpty());
    }
}
