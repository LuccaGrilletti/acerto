package br.com.acerto.order;

import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;

import java.util.Set;
import java.util.UUID;

/** A requested line of an order, before it is validated against the offering. */
public record OrderLine(UUID offeringId, MealSize size, Set<DishOption> options, int quantity) {
}
