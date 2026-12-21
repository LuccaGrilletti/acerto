package br.com.acerto.order;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * An order as it would be placed now, after every rule passed, for the customer to review
 * (ADR-0013). Nothing is recorded. The items are not saved; they only carry the names and prices
 * that placing would snapshot.
 *
 * @param balanceAfter what the customer would owe after the order (negative is credit)
 * @param cancelUntil  until when the customer could cancel it
 */
public record OrderPreview(LocalDate deliveryDate, List<OrderItem> items, BigDecimal total,
                           BigDecimal balanceAfter, LocalDateTime cancelUntil) {
}
