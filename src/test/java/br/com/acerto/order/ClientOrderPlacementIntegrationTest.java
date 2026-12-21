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
 * Customers placing their own orders (ADR-0013): the ordering window of each sale mode, the debt
 * limit and ownership. Uses the defaults of application.yaml: stock closes at 20:00 of its day,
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
        UUID menu = menuService.createForWeekOf(MONDAY).getId();
        nhoqueMonday = menuService.addStockOffering(menu, MONDAY, nhoque, 0, 10).getId();
        panquecaMonday = menuService.addStockOffering(menu, MONDAY, panqueca, 0, 10).getId();
        lasanhaTuesday = menuService.addPreOrderOffering(menu, TUESDAY, lasanha).getId();
        menuService.publish(menu);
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

    private Order place(UUID client, LocalDate day, UUID offering, int quantity) {
        return clientOrders.place(client, day, List.of(new OrderLine(offering, MealSize.LARGE, Set.of(), quantity)));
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
                new OrderLine(panquecaMonday, MealSize.LARGE, Set.of(), 6)));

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
        assertRule(OrderRule.EMPTY_ORDER, () -> clientOrders.place(jane, MONDAY, List.of()));
        assertRule(OrderRule.OFFERING_NOT_FOUND, () -> place(jane, MONDAY, UUID.randomUUID(), 1));
        assertEquals(0, orderCount());
    }
}
