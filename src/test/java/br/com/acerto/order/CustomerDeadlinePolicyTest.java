package br.com.acerto.order;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerDeadlinePolicyTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private final CustomerDeadlinePolicy policy = new CustomerDeadlinePolicy(LocalTime.of(23, 30));

    @Test
    @DisplayName("The deadline is the configured time of the delivery day, exclusive")
    void deadline() {
        assertEquals(MONDAY.atTime(23, 30), policy.deadlineFor(MONDAY));
        assertTrue(policy.isOpen(MONDAY, MONDAY.minusDays(3).atTime(9, 0)));
        assertTrue(policy.isOpen(MONDAY, MONDAY.atTime(23, 29, 59)));
        assertFalse(policy.isOpen(MONDAY, MONDAY.atTime(23, 30)));
        assertFalse(policy.isOpen(MONDAY, MONDAY.plusDays(1).atTime(8, 0)));
    }

    @Test
    @DisplayName("The last closed day is today once the deadline passed, yesterday before it")
    void lastClosedDay() {
        assertEquals(MONDAY.minusDays(1), policy.lastClosedDay(MONDAY.atTime(23, 29)));
        assertEquals(MONDAY, policy.lastClosedDay(MONDAY.atTime(23, 30)));
        assertEquals(MONDAY, policy.lastClosedDay(LocalDateTime.of(MONDAY.plusDays(1), LocalTime.MIDNIGHT).minusNanos(1)));
    }

    @Test
    @DisplayName("Requires a time")
    void requiresTime() {
        assertThrows(IllegalArgumentException.class, () -> new CustomerDeadlinePolicy(null));
    }
}
