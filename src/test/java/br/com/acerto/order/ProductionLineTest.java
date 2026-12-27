package br.com.acerto.order;

import br.com.acerto.menu.Dish;
import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.WeeklyMenu;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductionLineTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final UUID JANE = UUID.randomUUID();
    private static final UUID JOHN = UUID.randomUUID();
    private static final Map<UUID, String> NAMES = Map.of(JANE, "Jane Doe", JOHN, "John Doe");

    private final WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
    private final MenuOffering strogonoff = menu.addStockOffering(MONDAY, Dish.create("Strogonoff", null,
            new BigDecimal("20"), new BigDecimal("25"), EnumSet.allOf(DishOption.class)), 50, 50);

    ProductionLineTest() {
        menu.publish();
    }

    private OrderItem item(MealSize size, int quantity, DishOption... options) {
        return OrderItem.of(strogonoff, size, Set.of(options), quantity);
    }

    private static Order order(UUID client, OrderItem... items) {
        return Order.place(client, MONDAY, List.of(items), UUID.randomUUID(), null, OrderActor.ADMIN,
                MONDAY.atTime(9, 0));
    }

    @Test
    @DisplayName("Splits a dish by size and options, plain meals first, with who ordered each")
    void splitsByOptions() {
        List<ProductionLine> lines = ProductionLine.of(List.of(
                order(JOHN, item(MealSize.LARGE, 1, DishOption.WITHOUT_BEANS), item(MealSize.LARGE, 1)),
                order(JANE, item(MealSize.LARGE, 2, DishOption.WITHOUT_BEANS),
                        item(MealSize.SMALL, 2, DishOption.PROTEIN_ONLY))), NAMES);

        assertEquals(List.of(
                new ProductionLine("Strogonoff", MealSize.SMALL, List.of(DishOption.PROTEIN_ONLY),
                        List.of(new ProductionLine.Buyer("Jane Doe", 2))),
                new ProductionLine("Strogonoff", MealSize.LARGE, List.of(),
                        List.of(new ProductionLine.Buyer("John Doe", 1))),
                new ProductionLine("Strogonoff", MealSize.LARGE, List.of(DishOption.WITHOUT_BEANS),
                        List.of(new ProductionLine.Buyer("Jane Doe", 2), new ProductionLine.Buyer("John Doe", 1)))),
                lines);
        assertEquals(3, lines.getLast().quantity());
    }

    @Test
    @DisplayName("Sums a client's orders, but keeps apart two clients with the same name")
    void sumsPerClient() {
        List<ProductionLine> lines = ProductionLine.of(List.of(
                order(JANE, item(MealSize.LARGE, 1)), order(JANE, item(MealSize.LARGE, 2)),
                order(JOHN, item(MealSize.LARGE, 1))), Map.of(JANE, "Ana", JOHN, "Ana"));

        assertEquals(1, lines.size());
        assertEquals(4, lines.getFirst().quantity());
        assertEquals(2, lines.getFirst().buyers().size());
    }

    @Test
    @DisplayName("Has no lines without orders")
    void emptyWithoutOrders() {
        assertTrue(ProductionLine.of(List.of(), NAMES).isEmpty());
    }
}
