package br.com.acerto.order;

import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.client.ClientService;
import br.com.acerto.menu.DishService;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuRule;
import br.com.acerto.menu.MenuRuleException;
import br.com.acerto.menu.WeeklyMenuService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.security.test.context.support.WithMockUser;

import static org.junit.jupiter.api.Assertions.*;

/** Editing a published menu with real orders and real locks (ADR-0017). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "ADMIN")
class PublishedMenuEditingIntegrationTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);

    @Autowired
    private WeeklyMenuService menuService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private ClientService clientService;

    @Autowired
    private DishService dishService;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID jane;
    private UUID menu;
    private UUID nhoque;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE clients, weekly_menus, dishes CASCADE");
        jane = clientService.register("Jane Doe", "11999990000").getId();
        UUID dish = dishService.register("Nhoque", null, new BigDecimal("20.00"), new BigDecimal("25.00"),
                Set.of()).getId();
        menu = menuService.createForWeekOf(MONDAY).getId();
        nhoque = menuService.addStockOffering(menu, MONDAY, dish, 5, 5).getId();
        menuService.publish(menu);
    }

    private Order order(MealSize size, int quantity) {
        return orderService.placeByAdmin(jane, MONDAY, List.of(new OrderLine(nhoque, size, Set.of(), quantity)),
                Settlement.payLater());
    }

    private static void assertRule(MenuRule expected, Executable action) {
        assertEquals(expected, assertThrows(MenuRuleException.class, action).getRule());
    }

    @Test
    @DisplayName("Removes an offering of a published menu while nobody ordered it")
    void removesWithoutOrders() {
        menuService.removeOffering(menu, nhoque);

        assertTrue(menuService.get(menu).getOfferings().isEmpty());
        assertTrue(orderService.availabilityOn(MONDAY).isEmpty());
    }

    @Test
    @DisplayName("Keeps an offering that had an order, even a cancelled one, but frees its quantity")
    void keepsOfferingWithCancelledOrder() {
        Order order = order(MealSize.LARGE, 3);
        assertRule(MenuRule.OFFERING_HAS_ORDERS, () -> menuService.removeOffering(menu, nhoque));
        assertRule(MenuRule.QUANTITY_BELOW_ORDERED, () -> menuService.changeStock(menu, nhoque, 0, 2));
        assertEquals(3, menuService.orderedMeals(menuService.get(menu)).get(nhoque).large());

        orderService.cancel(order.getId(), "Viajou");

        assertRule(MenuRule.OFFERING_HAS_ORDERS, () -> menuService.removeOffering(menu, nhoque));
        menuService.changeStock(menu, nhoque, 0, 2);
        assertEquals(2, orderService.availabilityOn(MONDAY).getFirst().remainingLarge());
    }

    @Test
    @DisplayName("A quantity raised on a published menu can be ordered right away")
    void sellsRaisedQuantity() {
        order(MealSize.LARGE, 5);
        menuService.changeStock(menu, nhoque, 5, 7);

        order(MealSize.LARGE, 2);

        assertEquals(0, orderService.availabilityOn(MONDAY).getFirst().remainingLarge());
    }

    @Test
    @DisplayName("Closed sales take the offering off sale, refuse new orders and keep the existing one")
    void closesSales() {
        Order existing = order(MealSize.LARGE, 1);

        menuService.closeSales(menu, nhoque);

        assertTrue(orderService.availabilityOn(MONDAY).isEmpty());
        OrderRuleException e = assertThrows(OrderRuleException.class, () -> order(MealSize.LARGE, 1));
        assertEquals(OrderRule.ORDERING_CLOSED, e.getRule());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE id = ?", Integer.class, existing.getId()));

        menuService.reopenSales(menu, nhoque);
        assertEquals(4, orderService.availabilityOn(MONDAY).getFirst().remainingLarge());
        order(MealSize.LARGE, 1);
    }

    @Test
    @DisplayName("An order and a lower quantity at the same time never leave more ordered than offered")
    void orderAndChangeRunOneAfterTheOther() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> ordering = () -> {
            start.await();
            try {
                order(MealSize.LARGE, 5);
                return true;
            } catch (OrderRuleException e) {
                return false;
            }
        };
        Callable<Boolean> lowering = () -> {
            start.await();
            try {
                menuService.changeStock(menu, nhoque, 5, 1);
                return true;
            } catch (MenuRuleException e) {
                return false;
            }
        };
        // The security context is per thread: carry the test's admin over to the pool.
        ExecutorService pool = new DelegatingSecurityContextExecutorService(Executors.newFixedThreadPool(2));
        try {
            Future<Boolean> ordered = pool.submit(ordering);
            Future<Boolean> lowered = pool.submit(lowering);
            start.countDown();
            assertNotEquals(ordered.get(30, TimeUnit.SECONDS), lowered.get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }
}
