package br.com.acerto.order;

import br.com.acerto.menu.Accompaniment;
import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.SaleMode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What a customer may order on a day (ADR-0013): every offering of the published menus, closed or
 * sold out ones included, so a dish does not silently disappear from the screen.
 */
public record CustomerMenu(LocalDate date, List<Offering> offerings) {

    public boolean isEmpty() {
        return offerings.isEmpty();
    }

    /** Whether anything of the day can still be ordered now. */
    public boolean isAnyAvailable() {
        return offerings.stream().flatMap(offering -> offering.choices().stream())
                .anyMatch(Choice::isAvailable);
    }

    /**
     * One dish on the day, with what its dish lets the customer choose and one choice per size it is sold
     * in (a stock offering registered with no meals of a size is not sold in that size).
     */
    public record Offering(UUID id, String dishName, String description, SaleMode saleMode,
                           Set<DishOption> options, List<Accompaniment> accompaniments, List<Choice> choices) {
    }

    /**
     * One size of an offering.
     *
     * @param listPrice the full price when {@code price} is promotional, else null
     * @param remaining meals left of a stock offering; null for a pre-order (no fixed limit)
     * @param closesAt  when it stops taking customer orders: its own window, never past the
     *                  customer deadline of its day
     * @param open      whether {@code closesAt} is still ahead
     */
    public record Choice(MealSize size, BigDecimal price, BigDecimal listPrice, Long remaining,
                         LocalDateTime closesAt, boolean open) {

        public boolean isSoldOut() {
            return remaining != null && remaining == 0;
        }

        /** Whether the customer can order it now. */
        public boolean isAvailable() {
            return open && !isSoldOut();
        }
    }
}
