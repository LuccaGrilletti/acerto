package br.com.acerto.menu;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DishTest {

    private static final BigDecimal SMALL = new BigDecimal("20");
    private static final BigDecimal LARGE = new BigDecimal("25.5");

    private static Dish nhoque() {
        return Dish.create("Nhoque", "Ao sugo", SMALL, LARGE, Set.of(DishOption.WITHOUT_BEANS));
    }

    @Test
    @DisplayName("Creates an active dish with trimmed text and prices at two decimal places")
    void createsDish() {
        Dish dish = Dish.create("  Nhoque  ", "  Ao sugo ", SMALL, LARGE, Set.of(DishOption.PROTEIN_ONLY));

        assertEquals("Nhoque", dish.getName());
        assertEquals("Ao sugo", dish.getDescription());
        assertEquals(new BigDecimal("20.00"), dish.getPriceSmall());
        assertEquals(new BigDecimal("25.50"), dish.getPriceLarge());
        assertEquals(Set.of(DishOption.PROTEIN_ONLY), dish.getOptions());
        assertTrue(dish.isActive());
    }

    @Test
    @DisplayName("Stores a blank description as null")
    void blankDescriptionBecomesNull() {
        Dish dish = Dish.create("Nhoque", "   ", SMALL, LARGE, Set.of());

        assertNull(dish.getDescription());
    }

    @Test
    @DisplayName("Accepts a dish without optional modifiers, including a null set")
    void acceptsNoOptions() {
        Dish dish = Dish.create("Nhoque", null, SMALL, LARGE, null);

        assertTrue(dish.getOptions().isEmpty());
        assertFalse(dish.allows(DishOption.WITHOUT_BEANS));
    }

    @Test
    @DisplayName("Accepts the same price for both sizes")
    void acceptsEqualPrices() {
        Dish dish = Dish.create("Nhoque", null, SMALL, SMALL, Set.of());

        assertEquals(dish.getPriceSmall(), dish.getPriceLarge());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @DisplayName("Rejects a blank name")
    void rejectsBlankName(String name) {
        assertThrows(IllegalArgumentException.class, () -> Dish.create(name, null, SMALL, LARGE, Set.of()));
    }

    @Test
    @DisplayName("Rejects a null name")
    void rejectsNullName() {
        assertThrows(IllegalArgumentException.class, () -> Dish.create(null, null, SMALL, LARGE, Set.of()));
    }

    @Test
    @DisplayName("Rejects a name longer than the column allows")
    void rejectsLongName() {
        String name = "a".repeat(Dish.NAME_MAX_LENGTH + 1);

        assertThrows(IllegalArgumentException.class, () -> Dish.create(name, null, SMALL, LARGE, Set.of()));
    }

    @Test
    @DisplayName("Rejects a description longer than the column allows")
    void rejectsLongDescription() {
        String description = "a".repeat(Dish.DESCRIPTION_MAX_LENGTH + 1);

        assertThrows(IllegalArgumentException.class,
                () -> Dish.create("Nhoque", description, SMALL, LARGE, Set.of()));
    }

    @Test
    @DisplayName("Rejects missing prices")
    void rejectsNullPrices() {
        assertThrows(IllegalArgumentException.class, () -> Dish.create("Nhoque", null, null, LARGE, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> Dish.create("Nhoque", null, SMALL, null, Set.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-1"})
    @DisplayName("Rejects a price that is zero or negative")
    void rejectsNonPositivePrice(String price) {
        BigDecimal value = new BigDecimal(price);

        assertThrows(IllegalArgumentException.class, () -> Dish.create("Nhoque", null, value, LARGE, Set.of()));
    }

    @Test
    @DisplayName("Rejects a price with more than two decimal places instead of rounding it")
    void rejectsFractionOfCent() {
        assertThrows(IllegalArgumentException.class,
                () -> Dish.create("Nhoque", null, new BigDecimal("20.005"), LARGE, Set.of()));
    }

    @Test
    @DisplayName("Rejects a price that does not fit the database column")
    void rejectsTooLargePrice() {
        BigDecimal huge = new BigDecimal("100000000");

        assertThrows(IllegalArgumentException.class, () -> Dish.create("Nhoque", null, SMALL, huge, Set.of()));
    }

    @Test
    @DisplayName("Rejects a large price lower than the small price")
    void rejectsLargeCheaperThanSmall() {
        assertThrows(IllegalArgumentException.class,
                () -> Dish.create("Nhoque", null, LARGE, SMALL, Set.of()));
    }

    @Test
    @DisplayName("Updates every field, replacing the allowed options")
    void updatesDish() {
        Dish dish = nhoque();

        dish.update("Nhoque de batata", null, new BigDecimal("22"), new BigDecimal("28"),
                Set.of(DishOption.PROTEIN_ONLY), List.of());

        assertEquals("Nhoque de batata", dish.getName());
        assertNull(dish.getDescription());
        assertEquals(new BigDecimal("22.00"), dish.getPriceSmall());
        assertEquals(new BigDecimal("28.00"), dish.getPriceLarge());
        assertEquals(Set.of(DishOption.PROTEIN_ONLY), dish.getOptions());
    }

    @Test
    @DisplayName("Keeps the previous data when an update is rejected")
    void keepsDataWhenUpdateIsRejected() {
        Dish dish = nhoque();

        assertThrows(IllegalArgumentException.class,
                () -> dish.update("Outro nome", "Outra", LARGE, SMALL, EnumSet.allOf(DishOption.class), List.of()));

        assertEquals("Nhoque", dish.getName());
        assertEquals("Ao sugo", dish.getDescription());
        assertEquals(new BigDecimal("20.00"), dish.getPriceSmall());
        assertEquals(Set.of(DishOption.WITHOUT_BEANS), dish.getOptions());
    }

    @Test
    @DisplayName("Does not expose the options for outside modification")
    void optionsAreUnmodifiable() {
        Dish dish = nhoque();

        assertThrows(UnsupportedOperationException.class, () -> dish.getOptions().add(DishOption.PROTEIN_ONLY));
    }

    @Test
    @DisplayName("Copies the options, so changing the caller's set does not change the dish")
    void copiesOptions() {
        Set<DishOption> options = new HashSet<>(Set.of(DishOption.WITHOUT_BEANS));
        Dish dish = Dish.create("Nhoque", null, SMALL, LARGE, options);

        options.add(DishOption.PROTEIN_ONLY);

        assertFalse(dish.allows(DishOption.PROTEIN_ONLY));
    }

    @Test
    @DisplayName("Deactivates and reactivates a dish")
    void deactivatesAndActivates() {
        Dish dish = nhoque();

        dish.deactivate();
        assertFalse(dish.isActive());

        dish.activate();
        assertTrue(dish.isActive());
    }

    @Test
    @DisplayName("Gives the price of each size")
    void pricePerSize() {
        Dish dish = nhoque();

        assertEquals(new BigDecimal("20.00"), dish.priceFor(MealSize.SMALL));
        assertEquals(new BigDecimal("25.50"), dish.priceFor(MealSize.LARGE));
    }

    @Test
    @DisplayName("Lists what comes with the dish first, then the extras, by name")
    void ordersAccompaniments() {
        Dish dish = Dish.create("Strogonoff", null, SMALL, LARGE, Set.of(), List.of(
                new Accompaniment("Queijo", new BigDecimal("3")), new Accompaniment(" Salada ", null),
                new Accompaniment("Batata palha", null)));

        assertEquals(List.of(new Accompaniment("Batata palha", null), new Accompaniment("Salada", null),
                new Accompaniment("Queijo", new BigDecimal("3.00"))), dish.getAccompaniments());
    }

    @Test
    @DisplayName("Rejects a repeated, blank, comma-separated or non-positively priced accompaniment")
    void rejectsInvalidAccompaniments() {
        assertThrows(IllegalArgumentException.class, () -> Dish.create("Strogonoff", null, SMALL, LARGE, Set.of(),
                List.of(new Accompaniment("Queijo", null), new Accompaniment("queijo", BigDecimal.ONE))));
        assertThrows(IllegalArgumentException.class, () -> new Accompaniment(" ", null));
        assertThrows(IllegalArgumentException.class, () -> new Accompaniment("Queijo, salada", null));
        assertThrows(IllegalArgumentException.class, () -> new Accompaniment("Queijo", BigDecimal.ZERO));
    }
}
