package br.com.acerto.menu;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * What the menu needs to know about orders to be edited after publishing (ADR-0017). The order
 * side implements it, so the menu does not depend on orders.
 */
public interface OfferingOrders {

    /**
     * The meals ordered of each offering that ever had an order, cancelled ones included. An
     * offering that never had one is absent from the map, and only then may it be removed.
     */
    Map<UUID, OrderedMeals> of(Collection<UUID> offeringIds);
}
