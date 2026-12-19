package br.com.acerto.menu;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PreOrderDeadlinePolicyTest {

    private static final LocalDate WEDNESDAY = LocalDate.of(2026, 12, 23);

    @Test
    @DisplayName("Closes pre-orders at 23:59 of the previous day by default")
    void defaultsToPreviousDayAt2359() {
        PreOrderDeadlinePolicy policy = new PreOrderDeadlinePolicy(1, LocalTime.of(23, 59));

        assertEquals(LocalDateTime.of(2026, 12, 22, 23, 59), policy.deadlineFor(WEDNESDAY));
    }

    @Test
    @DisplayName("Allows closing on the day itself when configured with zero days before")
    void allowsSameDay() {
        PreOrderDeadlinePolicy policy = new PreOrderDeadlinePolicy(0, LocalTime.of(9, 0));

        assertEquals(LocalDateTime.of(2026, 12, 23, 9, 0), policy.deadlineFor(WEDNESDAY));
    }

    @Test
    @DisplayName("Crosses month boundaries")
    void crossesMonths() {
        PreOrderDeadlinePolicy policy = new PreOrderDeadlinePolicy(2, LocalTime.of(18, 0));

        assertEquals(LocalDateTime.of(2026, 11, 29, 18, 0), policy.deadlineFor(LocalDate.of(2026, 12, 1)));
    }

    @Test
    @DisplayName("Rejects an invalid configuration at startup")
    void rejectsInvalidConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new PreOrderDeadlinePolicy(-1, LocalTime.NOON));
        assertThrows(IllegalArgumentException.class, () -> new PreOrderDeadlinePolicy(1, null));
    }
}
