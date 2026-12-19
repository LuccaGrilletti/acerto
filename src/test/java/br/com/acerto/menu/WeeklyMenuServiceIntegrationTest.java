package br.com.acerto.menu;

import br.com.acerto.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs WeeklyMenuService against a real PostgreSQL: the offerings mapping, the fetch plan used by
 * the views, the week uniqueness and the reaction to a deactivated dish all depend on the schema.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "ADMIN")
class WeeklyMenuServiceIntegrationTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final LocalDate WEDNESDAY = MONDAY.plusDays(2);

    @Autowired
    private WeeklyMenuService service;

    @Autowired
    private DishService dishService;

    @Autowired
    private JdbcTemplate jdbc;

    private Dish nhoque;
    private Dish panqueca;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE weekly_menus, dishes CASCADE");
        nhoque = dishService.register("Nhoque", null, new BigDecimal("20"), new BigDecimal("25"), Set.of());
        panqueca = dishService.register("Panqueca", null, new BigDecimal("20"), new BigDecimal("25"), Set.of());
    }

    @Test
    @DisplayName("Creates a draft menu for the Monday of the week containing the given day")
    void createsForWeekOfAnyDay() {
        WeeklyMenu menu = service.createForWeekOf(WEDNESDAY);

        WeeklyMenu stored = service.get(menu.getId());
        assertEquals(MONDAY, stored.getWeekStart());
        assertTrue(stored.isDraft());
    }

    @Test
    @DisplayName("Rejects a second menu for the same week")
    void rejectsDuplicateWeek() {
        service.createForWeekOf(MONDAY);

        assertThrows(DuplicateWeeklyMenuException.class, () -> service.createForWeekOf(WEDNESDAY));
    }

    @Test
    @DisplayName("Stores stock and pre-order offerings, the deadline coming from the configured policy")
    void storesOfferings() {
        UUID menuId = service.createForWeekOf(MONDAY).getId();

        MenuOffering stock = service.addStockOffering(menuId, WEDNESDAY, nhoque.getId(), 10, 4);
        MenuOffering preOrder = service.addPreOrderOffering(menuId, WEDNESDAY, panqueca.getId());

        assertNotNull(stock.getId());
        assertNotNull(preOrder.getId());
        WeeklyMenu stored = service.get(menuId);
        // Read outside the service transaction: fails if offerings or dishes were not fetched.
        List<MenuOffering> wednesday = stored.offeringsOn(WEDNESDAY);
        assertEquals(List.of("Nhoque", "Panqueca"), wednesday.stream().map(o -> o.getDish().getName()).toList());
        assertEquals(10, wednesday.get(0).getSmallQuantity());
        assertEquals(4, wednesday.get(0).getLargeQuantity());
        assertEquals(SaleMode.PRE_ORDER, wednesday.get(1).getSaleMode());
        assertEquals(LocalDateTime.of(2026, 12, 22, 23, 59), wednesday.get(1).getOrderDeadline());
    }

    @Test
    @DisplayName("Rejects a dish twice on the same day, leaving the menu unchanged")
    void rejectsDuplicateDishOnDay() {
        UUID menuId = service.createForWeekOf(MONDAY).getId();
        service.addStockOffering(menuId, WEDNESDAY, nhoque.getId(), 10, 4);

        MenuRuleException e = assertThrows(MenuRuleException.class,
                () -> service.addPreOrderOffering(menuId, WEDNESDAY, nhoque.getId()));

        assertEquals(MenuRule.DISH_ALREADY_ON_DAY, e.getRule());
        assertEquals(1, service.get(menuId).getOfferings().size());
    }

    @Test
    @DisplayName("Removes an offering")
    void removesOffering() {
        UUID menuId = service.createForWeekOf(MONDAY).getId();
        UUID offeringId = service.addStockOffering(menuId, WEDNESDAY, nhoque.getId(), 10, 4).getId();

        service.removeOffering(menuId, offeringId);

        assertTrue(service.get(menuId).getOfferings().isEmpty());
    }

    @Test
    @DisplayName("Publishes a menu, which then rejects changes")
    void publishesMenu() {
        UUID menuId = service.createForWeekOf(MONDAY).getId();
        service.addStockOffering(menuId, WEDNESDAY, nhoque.getId(), 10, 4);

        service.publish(menuId);

        assertEquals(MenuStatus.PUBLISHED, service.get(menuId).getStatus());
        MenuRuleException e = assertThrows(MenuRuleException.class,
                () -> service.addStockOffering(menuId, MONDAY, panqueca.getId(), 1, 1));
        assertEquals(MenuRule.MENU_NOT_DRAFT, e.getRule());
    }

    @Test
    @DisplayName("Deactivating a dish removes it from draft menus but keeps it on published ones")
    void deactivatedDishLeavesDraftMenus() {
        UUID draftId = service.createForWeekOf(MONDAY).getId();
        service.addStockOffering(draftId, MONDAY, nhoque.getId(), 5, 5);
        service.addPreOrderOffering(draftId, WEDNESDAY, nhoque.getId());
        service.addStockOffering(draftId, WEDNESDAY, panqueca.getId(), 5, 5);
        UUID publishedId = service.createForWeekOf(MONDAY.minusWeeks(1)).getId();
        service.addStockOffering(publishedId, MONDAY.minusWeeks(1), nhoque.getId(), 5, 5);
        service.publish(publishedId);

        dishService.deactivate(nhoque.getId());

        List<MenuOffering> draftOfferings = service.get(draftId).getOfferings();
        assertEquals(1, draftOfferings.size());
        assertEquals("Panqueca", draftOfferings.getFirst().getDish().getName());
        assertEquals(1, service.get(publishedId).getOfferings().size());
    }

    @Test
    @DisplayName("Lists menus with the most recent week first")
    void listsMostRecentFirst() {
        service.createForWeekOf(MONDAY.minusWeeks(1));
        service.createForWeekOf(MONDAY.plusWeeks(1));
        service.createForWeekOf(MONDAY);

        List<LocalDate> weeks = service.list().stream().map(WeeklyMenu::getWeekStart).toList();

        assertEquals(List.of(MONDAY.plusWeeks(1), MONDAY, MONDAY.minusWeeks(1)), weeks);
    }

    @Test
    @DisplayName("Throws WeeklyMenuNotFoundException for an unknown menu and DishNotFoundException for an unknown dish")
    void throwsForUnknownIds() {
        UUID menuId = service.createForWeekOf(MONDAY).getId();
        UUID unknown = UUID.randomUUID();

        assertThrows(WeeklyMenuNotFoundException.class, () -> service.get(unknown));
        assertThrows(WeeklyMenuNotFoundException.class, () -> service.publish(unknown));
        assertThrows(DishNotFoundException.class, () -> service.addStockOffering(menuId, MONDAY, unknown, 1, 1));
    }

    @Test
    @DisplayName("Database rejects a stock offering without quantities, backing the domain rule")
    void databaseEnforcesSaleModeShape() {
        UUID menuId = service.createForWeekOf(MONDAY).getId();

        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO menu_offerings (id, weekly_menu_id, offering_date, dish_id, sale_mode)
                VALUES (?, ?, ?, ?, 'STOCK')""", UUID.randomUUID(), menuId, MONDAY, nhoque.getId()));
    }

    @Test
    @DisplayName("Database rejects a menu that does not start on a Monday")
    void databaseEnforcesMonday() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO weekly_menus (id, week_start, status) VALUES (?, ?, 'DRAFT')",
                UUID.randomUUID(), WEDNESDAY));
    }
}
