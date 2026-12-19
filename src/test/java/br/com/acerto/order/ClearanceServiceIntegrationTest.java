package br.com.acerto.order;

import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.client.ClientService;
import br.com.acerto.menu.DishService;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.MenuRule;
import br.com.acerto.menu.MenuRuleException;
import br.com.acerto.menu.WeeklyMenu;
import br.com.acerto.menu.WeeklyMenuService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the clearance flow against PostgreSQL: leftovers come from SQL sums over active orders,
 * and moving them must update source offerings and create the clearance in one transaction.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "ADMIN")
class ClearanceServiceIntegrationTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final LocalDate SATURDAY = MONDAY.plusDays(5);
    private static final BigDecimal PRICE_P = new BigDecimal("12.00");
    private static final BigDecimal PRICE_G = new BigDecimal("15.00");

    @Autowired
    private ClearanceService clearance;

    @Autowired
    private OrderService orderService;

    @Autowired
    private WeeklyMenuService menuService;

    @Autowired
    private DishService dishService;

    @Autowired
    private ClientService clientService;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID menuId;
    private UUID jane;
    private UUID nhoqueMonday;
    private UUID panquecaTuesday;
    private UUID nhoqueWednesday;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE clients, weekly_menus, dishes CASCADE");
        jane = clientService.register("Jane Doe", "11999990000").getId();
        UUID john = clientService.register("John Doe", "11888880000").getId();
        UUID nhoque = dishService.register("Nhoque", null, new BigDecimal("20"), new BigDecimal("25"), Set.of()).getId();
        UUID panqueca = dishService.register("Panqueca", null, new BigDecimal("18"), new BigDecimal("22"), Set.of()).getId();
        UUID picadinho = dishService.register("Picadinho", null, new BigDecimal("22"), new BigDecimal("28"), Set.of()).getId();
        menuId = menuService.createForWeekOf(MONDAY).getId();
        nhoqueMonday = menuService.addStockOffering(menuId, MONDAY, nhoque, 5, 10).getId();
        panquecaTuesday = menuService.addStockOffering(menuId, MONDAY.plusDays(1), panqueca, 4, 4).getId();
        nhoqueWednesday = menuService.addStockOffering(menuId, MONDAY.plusDays(2), nhoque, 2, 2).getId();
        menuService.addPreOrderOffering(menuId, MONDAY.plusDays(3), picadinho);
        menuService.publish(menuId);

        place(jane, MONDAY, nhoqueMonday, MealSize.LARGE, 3);
        place(john, MONDAY.plusDays(1), panquecaTuesday, MealSize.SMALL, 4);
        Order cancelled = place(john, MONDAY, nhoqueMonday, MealSize.SMALL, 5);
        orderService.cancel(cancelled.getId(), "Desistiu");
    }

    private Order place(UUID client, LocalDate day, UUID offering, MealSize size, int quantity) {
        return orderService.placeByAdmin(client, day, List.of(new OrderLine(offering, size, Set.of(), quantity)),
                Settlement.payLater());
    }

    private static void assertRule(MenuRule expected, Executable action) {
        MenuRuleException e = assertThrows(MenuRuleException.class, action);
        assertEquals(expected, e.getRule());
    }

    private List<ClearanceService.LeftoverCount> countsAsRegistered() {
        return clearance.leftoversOf(menuId).stream()
                .map(l -> new ClearanceService.LeftoverCount(l.offering().getId(), (int) l.small(), (int) l.large()))
                .toList();
    }

    private MenuOffering offering(UUID id) {
        return menuService.get(menuId).getOfferings().stream().filter(o -> o.getId().equals(id)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("Leftovers are stock minus active orders, per stock offering; pre-orders and cancelled orders do not count")
    void computesLeftovers() {
        List<ClearanceService.Leftover> leftovers = clearance.leftoversOf(menuId);

        assertEquals(List.of(nhoqueMonday, panquecaTuesday, nhoqueWednesday),
                leftovers.stream().map(l -> l.offering().getId()).toList());
        assertEquals(5, leftovers.get(0).small());
        assertEquals(7, leftovers.get(0).large());
        assertEquals(0, leftovers.get(1).small());
        assertEquals(4, leftovers.get(1).large());
    }

    @Test
    @DisplayName("Creates the clearance in the same week: counted leftovers summed per dish, at the clearance prices")
    void createsClearanceInSameWeek() {
        List<ClearanceService.LeftoverCount> counts = List.of(
                new ClearanceService.LeftoverCount(nhoqueMonday, 4, 7),
                new ClearanceService.LeftoverCount(panquecaTuesday, 0, 4),
                new ClearanceService.LeftoverCount(nhoqueWednesday, 2, 2));

        ClearanceService.Result result = clearance.create(menuId, SATURDAY, counts, PRICE_P, PRICE_G);

        assertEquals(menuId, result.menuId());
        assertTrue(result.published());
        assertEquals(2, result.offerings());
        List<OfferingAvailability> saturday = orderService.availabilityOn(SATURDAY);
        assertEquals(List.of("Nhoque", "Panqueca"), saturday.stream().map(a -> a.offering().getDish().getName()).toList());
        assertEquals(6L, saturday.get(0).remainingSmall());
        assertEquals(9L, saturday.get(0).remainingLarge());
        assertTrue(saturday.get(0).offering().isClearance());
        assertEquals(PRICE_G, saturday.get(1).offering().priceFor(MealSize.LARGE));
    }

    @Test
    @DisplayName("Leftovers leave the source offerings, which keep exactly what was ordered")
    void movesLeftoversOutOfSource() {
        clearance.create(menuId, SATURDAY, countsAsRegistered(), PRICE_P, PRICE_G);

        MenuOffering monday = offering(nhoqueMonday);
        assertEquals(0, monday.getSmallQuantity());
        assertEquals(3, monday.getLargeQuantity());
        assertEquals(4, offering(panquecaTuesday).getSmallQuantity());
        assertEquals(0, offering(panquecaTuesday).getLargeQuantity());
        assertEquals(0, offering(nhoqueWednesday).getSmallQuantity());
        assertEquals(0L, orderService.availabilityOn(MONDAY).getFirst().remainingLarge());
    }

    @Test
    @DisplayName("An order from the clearance is charged the clearance price and keeps the full price")
    void ordersFromClearance() {
        clearance.create(menuId, SATURDAY, countsAsRegistered(), PRICE_P, PRICE_G);
        UUID nhoqueSaturday = orderService.availabilityOn(SATURDAY).getFirst().offering().getId();

        Order order = place(jane, SATURDAY, nhoqueSaturday, MealSize.LARGE, 2);

        assertEquals(new BigDecimal("30.00"), order.getTotal());
        assertEquals(new BigDecimal("25.00"), order.getItems().getFirst().getListPrice());
    }

    @Test
    @DisplayName("On a day of a week without menu, creates and publishes that week's menu")
    void createsMenuForAnotherWeek() {
        LocalDate nextMonday = MONDAY.plusWeeks(1);

        ClearanceService.Result result = clearance.create(menuId, nextMonday, countsAsRegistered(), PRICE_P, PRICE_G);

        assertNotEquals(menuId, result.menuId());
        WeeklyMenu next = menuService.get(result.menuId());
        assertEquals(nextMonday, next.getWeekStart());
        assertFalse(next.isDraft());
        assertEquals(2, orderService.availabilityOn(nextMonday).size());
    }

    @Test
    @DisplayName("Keeps an existing draft menu as a draft, so the admin publishes it when ready")
    void keepsDraftTargetAsDraft() {
        UUID draft = menuService.createForWeekOf(MONDAY.plusWeeks(1)).getId();

        ClearanceService.Result result = clearance.create(menuId, MONDAY.plusWeeks(1).plusDays(2), countsAsRegistered(),
                PRICE_P, PRICE_G);

        assertEquals(draft, result.menuId());
        assertFalse(result.published());
        assertTrue(orderService.availabilityOn(MONDAY.plusWeeks(1).plusDays(2)).isEmpty());
    }

    @Test
    @DisplayName("Refuses a day with offerings, leaving the source stock untouched")
    void refusesDayWithOfferings() {
        assertRule(MenuRule.CLEARANCE_DAY_NOT_EMPTY,
                () -> clearance.create(menuId, MONDAY, countsAsRegistered(), PRICE_P, PRICE_G));

        assertEquals(10, offering(nhoqueMonday).getLargeQuantity());
    }

    @Test
    @DisplayName("Refuses an empty clearance, rolling back the source stock changes")
    void refusesEmptyClearance() {
        List<ClearanceService.LeftoverCount> zeros = List.of(
                new ClearanceService.LeftoverCount(nhoqueMonday, 0, 0),
                new ClearanceService.LeftoverCount(panquecaTuesday, 0, 0));

        assertRule(MenuRule.CLEARANCE_EMPTY, () -> clearance.create(menuId, SATURDAY, zeros, PRICE_P, PRICE_G));

        assertEquals(10, offering(nhoqueMonday).getLargeQuantity());
        assertEquals(4, offering(panquecaTuesday).getLargeQuantity());
    }

    @Test
    @DisplayName("Refuses negative counts, offerings of another menu, repeated offerings and missing prices")
    void refusesInvalidInput() {
        assertRule(MenuRule.CLEARANCE_INVALID_QUANTITY, () -> clearance.create(menuId, SATURDAY,
                List.of(new ClearanceService.LeftoverCount(nhoqueMonday, -1, 0)), PRICE_P, PRICE_G));
        assertRule(MenuRule.OFFERING_NOT_FOUND, () -> clearance.create(menuId, SATURDAY,
                List.of(new ClearanceService.LeftoverCount(UUID.randomUUID(), 1, 0)), PRICE_P, PRICE_G));
        assertRule(MenuRule.OFFERING_NOT_FOUND, () -> clearance.create(menuId, SATURDAY, List.of(
                new ClearanceService.LeftoverCount(nhoqueMonday, 1, 0),
                new ClearanceService.LeftoverCount(nhoqueMonday, 1, 0)), PRICE_P, PRICE_G));
        assertThrows(IllegalArgumentException.class,
                () -> clearance.create(menuId, SATURDAY, countsAsRegistered(), null, PRICE_G));
    }
}
