package br.com.acerto.order;

import br.com.acerto.menu.Dish;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.WeeklyMenu;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CustomerOrderingPolicyTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final LocalDate TUESDAY = MONDAY.plusDays(1);

    private final CustomerOrderingPolicy policy =
            new CustomerOrderingPolicy(LocalTime.of(20, 0), new BigDecimal("300"));

    private static Dish dish() {
        return Dish.create("Nhoque", null, new BigDecimal("20"), new BigDecimal("25"), Set.of());
    }

    @Test
    @DisplayName("A stock offering takes customer orders until the cutoff of its own day, exclusive")
    void stockClosesAtCutoffOfItsDay() {
        MenuOffering offering = WeeklyMenu.startingOn(MONDAY).addStockOffering(TUESDAY, dish(), 5, 5);

        assertEquals(TUESDAY.atTime(20, 0), policy.closesAt(offering));
        assertTrue(policy.isOpen(offering, MONDAY.atTime(9, 0)));
        assertTrue(policy.isOpen(offering, TUESDAY.atTime(19, 59, 59)));
        assertFalse(policy.isOpen(offering, TUESDAY.atTime(20, 0)));
    }

    @Test
    @DisplayName("A stock offering of a past day is closed")
    void pastDayIsClosed() {
        MenuOffering offering = WeeklyMenu.startingOn(MONDAY).addStockOffering(MONDAY, dish(), 5, 5);

        assertFalse(policy.isOpen(offering, TUESDAY.atTime(8, 0)));
    }

    @Test
    @DisplayName("A pre-order closes at the deadline stored on the offering, not at the stock cutoff")
    void preOrderClosesAtItsDeadline() {
        MenuOffering offering = WeeklyMenu.startingOn(MONDAY)
                .addPreOrderOffering(TUESDAY, dish(), MONDAY.atTime(23, 59));

        assertEquals(MONDAY.atTime(23, 59), policy.closesAt(offering));
        assertTrue(policy.isOpen(offering, MONDAY.atTime(23, 58)));
        assertFalse(policy.isOpen(offering, MONDAY.atTime(23, 59)));
        assertFalse(policy.isOpen(offering, TUESDAY.atTime(9, 0)));
    }

    @Test
    @DisplayName("The debt limit may be reached but not passed, and credit counts in the customer's favour")
    void debtLimit() {
        assertFalse(policy.exceedsDebtLimit(new BigDecimal("280.00"), new BigDecimal("20.00")));
        assertTrue(policy.exceedsDebtLimit(new BigDecimal("280.00"), new BigDecimal("20.01")));
        assertFalse(policy.exceedsDebtLimit(new BigDecimal("-50.00"), new BigDecimal("350.00")));
        assertTrue(policy.exceedsDebtLimit(new BigDecimal("400.00"), new BigDecimal("1.00")));
    }

    @Test
    @DisplayName("The stock cutoff may equal the customer deadline but not come after it")
    void cutoffNotAfterCustomerDeadline() {
        CustomerDeadlinePolicy deadline = new CustomerDeadlinePolicy(LocalTime.of(23, 30));

        assertDoesNotThrow(() -> new CustomerOrderingPolicy(LocalTime.of(23, 30), BigDecimal.TEN)
                .requireConsistentWith(deadline));
        assertThrows(IllegalStateException.class, () -> new CustomerOrderingPolicy(LocalTime.of(23, 31),
                BigDecimal.TEN).requireConsistentWith(deadline));
    }

    @Test
    @DisplayName("Requires a cutoff and a positive debt limit in cents")
    void validatesValues() {
        assertThrows(IllegalArgumentException.class, () -> new CustomerOrderingPolicy(null, BigDecimal.TEN));
        assertThrows(IllegalArgumentException.class, () -> new CustomerOrderingPolicy(LocalTime.NOON, null));
        assertThrows(IllegalArgumentException.class,
                () -> new CustomerOrderingPolicy(LocalTime.NOON, BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new CustomerOrderingPolicy(LocalTime.NOON, new BigDecimal("10.001")));
        assertEquals(new BigDecimal("300.00"), policy.debtLimit());
    }
}
