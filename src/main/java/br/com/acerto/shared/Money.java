package br.com.acerto.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Validation shared by every money column, all of them NUMERIC(10, 2). Amounts with fractions of
 * a cent are rejected, never rounded, because silently rounding money hides mistakes.
 */
public final class Money {

    public static final int SCALE = 2;
    /** NUMERIC(10, 2) leaves 8 digits before the decimal point. */
    public static final int INTEGER_DIGITS = 8;

    private Money() {
    }

    /** A present amount, greater than zero, returned with two decimal places. */
    public static BigDecimal requirePositive(BigDecimal amount, String label) {
        BigDecimal valid = requireValid(amount, label);
        if (valid.signum() <= 0) {
            throw new IllegalArgumentException(label + " must be positive");
        }
        return valid;
    }

    /** A present amount of either sign, but not zero, returned with two decimal places. */
    public static BigDecimal requireNonZero(BigDecimal amount, String label) {
        BigDecimal valid = requireValid(amount, label);
        if (valid.signum() == 0) {
            throw new IllegalArgumentException(label + " must not be zero");
        }
        return valid;
    }

    private static BigDecimal requireValid(BigDecimal amount, String label) {
        if (amount == null) {
            throw new IllegalArgumentException(label + " is required");
        }
        BigDecimal scaled;
        try {
            scaled = amount.setScale(SCALE, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(label + " must have at most two decimal places");
        }
        if (scaled.precision() - scaled.scale() > INTEGER_DIGITS) {
            throw new IllegalArgumentException(label + " is too large");
        }
        return scaled;
    }
}
