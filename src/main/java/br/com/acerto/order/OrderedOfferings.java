package br.com.acerto.order;

import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.OfferingOrders;
import br.com.acerto.menu.OrderedMeals;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Tells the menu side what was ordered of its offerings (ADR-0017). */
@Component
@RequiredArgsConstructor
class OrderedOfferings implements OfferingOrders {

    private final OrderItemRepository items;

    @Override
    public Map<UUID, OrderedMeals> of(Collection<UUID> offeringIds) {
        if (offeringIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, OrderedMeals> meals = new HashMap<>();
        items.findOrderedOfferingIds(offeringIds).forEach(id -> meals.put(id, OrderedMeals.NONE));
        items.sumOrderedByOffering(offeringIds).forEach(sum -> meals.computeIfPresent(sum.getOfferingId(),
                (id, sofar) -> sum.getSize() == MealSize.SMALL
                        ? new OrderedMeals(sum.getQuantity(), sofar.large())
                        : new OrderedMeals(sofar.small(), sum.getQuantity())));
        return meals;
    }
}
