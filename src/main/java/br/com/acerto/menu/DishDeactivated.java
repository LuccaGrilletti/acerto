package br.com.acerto.menu;

import java.util.UUID;

/**
 * Published when a dish is deactivated, so other parts (draft menus) can react without
 * DishService depending on them. Handled synchronously, inside the same transaction.
 */
public record DishDeactivated(UUID dishId) {
}
