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
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Customers confirming pickups and cancelling their own orders, and the admin's queue of orders
 * left without answer (ADR-0012). The clock is moved by hand around the 23:30 deadline.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, ClientOrdersIntegrationTest.Clocks.class})
class ClientOrdersIntegrationTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);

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
    private UUID nhoqueMonday;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE clients, weekly_menus, dishes CASCADE");
        clock.set(MONDAY.minusDays(2).atTime(10, 0));
        asAdmin();
        jane = clientService.register("Jane Doe", "11999990000").getId();
        john = clientService.register("John Doe", "11888880000").getId();
        UUID nhoque = dishService.register("Nhoque", null, new BigDecimal("20.00"), new BigDecimal("25.00"),
                Set.of()).getId();
        UUID menu = menuService.createForWeekOf(MONDAY).getId();
        nhoqueMonday = menuService.addStockOffering(menu, MONDAY, nhoque, 0, 10).getId();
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

    private Order orderFor(UUID client, Settlement settlement) {
        asAdmin();
        return orderService.placeByAdmin(client, MONDAY,
                List.of(new OrderLine(nhoqueMonday, MealSize.LARGE, Set.of(), 2)), settlement);
    }

    private static void assertRule(OrderRule expected, Executable action) {
        OrderRuleException e = assertThrows(OrderRuleException.class, action);
        assertEquals(expected, e.getRule());
    }

    @Test
    @DisplayName("Before the delivery day the customer may cancel but not confirm a pickup")
    void beforeDeliveryDay() {
        Order order = orderFor(jane, Settlement.payLater());
        asClient(jane);

        ClientOrderView view = clientOrders.list(jane).getFirst();
        assertEquals(ClientOrderView.Status.OPEN, view.status());
        assertTrue(view.canCancel());
        assertFalse(view.canConfirmPickup());
        assertEquals(MONDAY.atTime(23, 30), view.deadline());
        assertRule(OrderRule.PICKUP_BEFORE_DELIVERY_DAY, () -> clientOrders.confirmPickup(jane, order.getId()));
    }

    @Test
    @DisplayName("A customer cancels until 23:29 of the delivery day, and the payment stays as credit")
    void cancelsUntilDeadline() {
        Order order = orderFor(jane, Settlement.payNow(PaymentMethod.PIX));
        clock.set(MONDAY.atTime(23, 29));
        asClient(jane);

        clientOrders.cancel(jane, order.getId());

        ClientOrderView view = clientOrders.list(jane).getFirst();
        assertEquals(ClientOrderView.Status.CANCELLED, view.status());
        assertFalse(view.canCancel());
        assertEquals(new BigDecimal("-50.00"), account.balance(jane));
        asAdmin();
        assertEquals(OrderActor.CLIENT, orderService.cancellationsOf(List.of(order.getId())).get(order.getId())
                .getCancelledBy());
    }

    @Test
    @DisplayName("From 23:30 the customer can no longer cancel, but can still say they picked it up")
    void deadlinePassed() {
        Order order = orderFor(jane, Settlement.payLater());
        clock.set(MONDAY.atTime(23, 30));
        asClient(jane);

        assertFalse(clientOrders.list(jane).getFirst().canCancel());
        assertRule(OrderRule.CUSTOMER_DEADLINE_PASSED, () -> clientOrders.cancel(jane, order.getId()));

        clientOrders.confirmPickup(jane, order.getId());
        assertEquals(ClientOrderView.Status.PICKED_UP, clientOrders.list(jane).getFirst().status());
        assertEquals(new BigDecimal("50.00"), account.balance(jane));
    }

    @Test
    @DisplayName("A picked-up order cannot be cancelled by the customer, and a cancelled one cannot be picked up")
    void pickupAndCancellationExclude() {
        Order picked = orderFor(jane, Settlement.payLater());
        Order cancelled = orderFor(jane, Settlement.payLater());
        clock.set(MONDAY.atTime(12, 0));
        asClient(jane);

        clientOrders.confirmPickup(jane, picked.getId());
        clientOrders.cancel(jane, cancelled.getId());

        assertRule(OrderRule.ALREADY_PICKED_UP, () -> clientOrders.cancel(jane, picked.getId()));
        assertRule(OrderRule.ALREADY_PICKED_UP, () -> clientOrders.confirmPickup(jane, picked.getId()));
        assertRule(OrderRule.ORDER_CANCELLED, () -> clientOrders.confirmPickup(jane, cancelled.getId()));
    }

    @Test
    @DisplayName("After 23:30, orders without an answer go to the admin, who settles them")
    void adminQueue() {
        Order silent = orderFor(jane, Settlement.payLater());
        Order picked = orderFor(john, Settlement.payLater());
        Order cancelledByAdmin = orderFor(john, Settlement.payLater());

        clock.set(MONDAY.atTime(23, 29));
        asAdmin();
        assertTrue(orderService.unsettled().isEmpty());

        clock.set(MONDAY.atTime(23, 30));
        asClient(john);
        clientOrders.confirmPickup(john, picked.getId());
        asAdmin();
        assertEquals(List.of(silent.getId(), cancelledByAdmin.getId()),
                orderService.unsettled().stream().map(Order::getId).toList());

        orderService.confirmPickup(silent.getId());
        orderService.cancel(cancelledByAdmin.getId(), "Não veio buscar");

        assertTrue(orderService.unsettled().isEmpty());
        assertEquals(OrderActor.ADMIN, orderService.pickupsOf(List.of(silent.getId())).get(silent.getId())
                .getConfirmedBy());
        assertRule(OrderRule.ALREADY_PICKED_UP, () -> orderService.confirmPickup(silent.getId()));
        assertRule(OrderRule.ORDER_CANCELLED, () -> orderService.confirmPickup(cancelledByAdmin.getId()));
    }

    @Test
    @DisplayName("A customer never sees or touches another customer's orders")
    void ownership() {
        Order johns = orderFor(john, Settlement.payLater());
        asClient(jane);

        assertTrue(clientOrders.list(jane).isEmpty());
        // Their own id with someone else's order: treated as not found.
        assertThrows(OrderNotFoundException.class, () -> clientOrders.cancel(jane, johns.getId()));
        assertThrows(OrderNotFoundException.class, () -> clientOrders.confirmPickup(jane, johns.getId()));
        // Someone else's id: refused by method security.
        assertThrows(AuthorizationDeniedException.class, () -> clientOrders.list(john));
        assertThrows(AuthorizationDeniedException.class, () -> clientOrders.cancel(john, johns.getId()));
        asAdmin();
        assertTrue(orderService.cancellationsOf(List.of(johns.getId())).isEmpty());
    }

    @Test
    @DisplayName("The list shows the price after discounts, and orders older than the history are left out")
    void listsWithDiscounts() {
        Order order = orderFor(jane, Settlement.payLater());
        asAdmin();
        orderService.grantDiscount(order.getId(), new BigDecimal("10.00"), "Ajudou na entrega");
        asClient(jane);

        ClientOrderView view = clientOrders.list(jane).getFirst();
        assertEquals(new BigDecimal("50.00"), view.total());
        assertEquals(new BigDecimal("40.00"), view.toPay());

        clock.set(MONDAY.plusDays(ClientOrders.HISTORY_DAYS + 1).atTime(9, 0));
        assertTrue(clientOrders.list(jane).isEmpty());
    }
}
