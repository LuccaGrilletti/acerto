package br.com.acerto.order;

import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.client.ClientService;
import br.com.acerto.account.ClientAccount;
import br.com.acerto.menu.Accompaniment;
import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.DishService;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.WeeklyMenuService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;

import static org.junit.jupiter.api.Assertions.*;

/** Orders of a dish with accompaniments, stored and read back (ADR-0018). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "ADMIN")
class AccompanimentOrdersIntegrationTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final BigDecimal SMALL = new BigDecimal("20.00");
    private static final BigDecimal LARGE = new BigDecimal("25.00");

    @Autowired
    private WeeklyMenuService menuService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private ClientService clientService;

    @Autowired
    private DishService dishService;

    @Autowired
    private ClientAccount account;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID jane;
    private UUID dish;
    private UUID offering;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE clients, weekly_menus, dishes CASCADE");
        jane = clientService.register("Jane Doe", "11999990000").getId();
        dish = dishService.register("Strogonoff", null, SMALL, LARGE, Set.of(DishOption.PROTEIN_ONLY, DishOption.WITHOUT_BEANS),
                List.of(new Accompaniment("Batata palha", null), new Accompaniment("Salada", null),
                        new Accompaniment("Queijo", new BigDecimal("3.00")))).getId();
        UUID menu = menuService.createForWeekOf(MONDAY).getId();
        offering = menuService.addStockOffering(menu, MONDAY, dish, 10, 10).getId();
        menuService.publish(menu);
    }

    private OrderLine line(int quantity, Set<String> without, Set<String> extras) {
        return new OrderLine(offering, MealSize.LARGE, Set.of(DishOption.PROTEIN_ONLY), quantity, without, extras);
    }

    private Order place(OrderLine... lines) {
        return orderService.placeByAdmin(jane, MONDAY, List.of(lines), Settlement.payLater());
    }

    @Test
    @DisplayName("Charges the extras per meal and reads the order back with each item once")
    void chargesAndReadsBack() {
        place(line(2, Set.of("Batata palha", "Salada"), Set.of("Queijo")), line(1, Set.of(), Set.of()));

        assertEquals(new BigDecimal("81.00"), account.balance(jane));
        Order stored = orderService.listOn(MONDAY).getFirst();
        assertEquals(2, stored.getItems().size());
        assertEquals(new BigDecimal("81.00"), stored.getTotal());
        OrderItem changed = stored.getItems().stream().filter(item -> item.getQuantity() == 2).findFirst().orElseThrow();
        assertEquals(List.of("Só prato principal", "Sem batata palha", "Sem salada", "Com queijo"), changed.getDetails());
        assertEquals(2, orderService.get(stored.getId()).getItems().size());
        assertEquals(1, orderService.availabilityOn(MONDAY).size());
        assertEquals(3, orderService.availabilityOn(MONDAY).getFirst().offering().getDish().getAccompaniments().size());
    }

    @Test
    @DisplayName("Editing the dish later changes neither the price nor the words of the order")
    void keepsSnapshot() {
        UUID id = place(line(1, Set.of("Salada"), Set.of("Queijo"))).getId();

        dishService.update(dish, "Strogonoff", null, SMALL, LARGE, Set.of(),
                List.of(new Accompaniment("Queijo", new BigDecimal("9.00"))));

        Order stored = orderService.get(id);
        assertEquals(new BigDecimal("28.00"), stored.getTotal());
        assertEquals(List.of("Só prato principal", "Sem salada", "Com queijo"), stored.getItems().getFirst().getDetails());
    }

    @Test
    @DisplayName("Refuses an accompaniment the dish does not have, or that changed between free and priced")
    void refusesChangedAccompaniment() {
        for (OrderLine line : List.of(line(1, Set.of("Farofa"), Set.of()), line(1, Set.of("Queijo"), Set.of()),
                line(1, Set.of(), Set.of("Salada")))) {
            OrderRuleException e = assertThrows(OrderRuleException.class, () -> place(line));
            assertEquals(OrderRule.ACCOMPANIMENT_CHANGED, e.getRule());
        }
        assertTrue(orderService.listOn(MONDAY).isEmpty());
    }

    @Test
    @DisplayName("Stored changes cannot be edited or deleted")
    void changesAreAppendOnly() {
        place(line(1, Set.of("Salada"), Set.of()));

        assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE order_item_accompaniments SET name = 'x'"));
        assertThrows(DataAccessException.class, () -> jdbc.update("DELETE FROM order_item_accompaniments"));
    }
}
