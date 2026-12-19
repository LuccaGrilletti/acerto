package br.com.acerto.order;

import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;

/**
 * An orderable offering with what is left of each size; null remaining means no fixed limit
 * (pre-order).
 */
public record OfferingAvailability(MenuOffering offering, Long remainingSmall, Long remainingLarge) {

    public Long remaining(MealSize size) {
        return size == MealSize.SMALL ? remainingSmall : remainingLarge;
    }

    public boolean isSoldOut() {
        return remainingSmall != null && remainingLarge != null && remainingSmall == 0 && remainingLarge == 0;
    }
}
