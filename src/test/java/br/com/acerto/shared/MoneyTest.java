package br.com.acerto.shared;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MoneyTest {

    @Test
    @DisplayName("Returns a positive amount with two decimal places")
    void normalizesPositive() {
        assertEquals(new BigDecimal("20.50"), Money.requirePositive(new BigDecimal("20.5"), "Amount"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-0.01"})
    @DisplayName("requirePositive rejects zero and negative amounts")
    void rejectsNonPositive(String amount) {
        assertThrows(IllegalArgumentException.class, () -> Money.requirePositive(new BigDecimal(amount), "Amount"));
    }

    @Test
    @DisplayName("requireNonZero accepts both signs and rejects zero")
    void requiresNonZero() {
        assertEquals(new BigDecimal("-5.00"), Money.requireNonZero(new BigDecimal("-5"), "Amount"));
        assertEquals(new BigDecimal("5.00"), Money.requireNonZero(new BigDecimal("5"), "Amount"));
        assertThrows(IllegalArgumentException.class, () -> Money.requireNonZero(new BigDecimal("0.00"), "Amount"));
    }

    @Test
    @DisplayName("Rejects a missing amount")
    void rejectsNull() {
        assertThrows(IllegalArgumentException.class, () -> Money.requirePositive(null, "Amount"));
        assertThrows(IllegalArgumentException.class, () -> Money.requireNonZero(null, "Amount"));
    }

    @Test
    @DisplayName("Rejects fractions of a cent instead of rounding")
    void rejectsFractionOfCent() {
        assertThrows(IllegalArgumentException.class, () -> Money.requirePositive(new BigDecimal("1.005"), "Amount"));
    }

    @Test
    @DisplayName("Accepts the largest amount the column holds and rejects one digit more")
    void checksColumnSize() {
        assertEquals(new BigDecimal("99999999.99"), Money.requirePositive(new BigDecimal("99999999.99"), "Amount"));
        assertThrows(IllegalArgumentException.class, () -> Money.requireNonZero(new BigDecimal("-100000000"), "Amount"));
    }
}
