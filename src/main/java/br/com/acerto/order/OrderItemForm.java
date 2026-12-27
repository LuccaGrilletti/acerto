package br.com.acerto.order;

import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;
import lombok.Getter;
import lombok.Setter;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * One row of the order form. {@code choice} encodes the offering and the size ("offeringId:SIZE"),
 * so a single select covers both. A row with no choice is ignored.
 */
@Getter
@Setter
public class OrderItemForm {

    private String choice;
    private Integer quantity = 1;
    private Set<DishOption> options = EnumSet.noneOf(DishOption.class);
    private AccompanimentPicks accompaniments = new AccompanimentPicks();

    static OrderItemForm copyOf(OrderItem item) {
        OrderItemForm row = new OrderItemForm();
        row.setChoice(item.getOffering().getId() + ":" + item.getSize().name());
        row.setQuantity(item.getQuantity());
        row.setOptions(item.getOptions().isEmpty()
                ? EnumSet.noneOf(DishOption.class)
                : EnumSet.copyOf(item.getOptions()));
        row.setAccompaniments(AccompanimentPicks.of(item));
        return row;
    }

    public boolean isFilled() {
        return choice != null && !choice.isBlank();
    }

    /** Whether the row is for this offering, in any size. */
    public boolean isFor(UUID offeringId) {
        return isFilled() && choice.startsWith(offeringId + ":");
    }

    /** Validation rule (bean property "choiceValid"): a filled row must name a real offering and size. */
    public boolean isChoiceValid() {
        if (!isFilled()) {
            return true;
        }
        try {
            parse();
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Validation rule (bean property "quantityValid"): a filled row needs a quantity of at least 1. */
    public boolean isQuantityValid() {
        return !isFilled() || (quantity != null && quantity >= 1);
    }

    OrderLine toLine() {
        String[] parts = parse();
        return new OrderLine(UUID.fromString(parts[0]), MealSize.valueOf(parts[1]),
                options == null ? Set.of() : options, quantity, accompaniments.without(), accompaniments.extras());
    }

    private String[] parse() {
        String[] parts = choice.split(":");
        if (parts.length != 2) {
            throw new IllegalArgumentException("Invalid choice: " + choice);
        }
        UUID.fromString(parts[0]);
        MealSize.valueOf(parts[1]);
        return parts;
    }
}
