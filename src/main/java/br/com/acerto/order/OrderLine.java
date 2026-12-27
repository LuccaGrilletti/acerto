package br.com.acerto.order;

import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;

import java.util.Set;
import java.util.UUID;

/**
 * A requested line of an order, before it is validated against the offering.
 *
 * @param without names of the accompaniments that come with the dish and are left out
 * @param extras  names of the priced accompaniments to add
 */
public record OrderLine(UUID offeringId, MealSize size, Set<DishOption> options, int quantity,
                        Set<String> without, Set<String> extras) {

    /** The dish as it comes, with its own accompaniments and no extras. */
    public OrderLine(UUID offeringId, MealSize size, Set<DishOption> options, int quantity) {
        this(offeringId, size, options, quantity, Set.of(), Set.of());
    }
}
