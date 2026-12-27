package br.com.acerto.clientarea;

import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;
import br.com.acerto.order.AccompanimentPicks;
import br.com.acerto.order.CustomerMenu;
import br.com.acerto.order.OrderLine;
import jakarta.validation.constraints.AssertTrue;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The customer's order form (ADR-0013): one row per offering and size, keyed "offeringId:SIZE", with
 * a quantity (0 leaves it out) and the modifiers for every meal of the row. The keys come from the
 * request, so the service still checks that each offering exists, is on the day and allows the
 * modifiers; this form only checks that they can be read.
 */
@Getter
@Setter
public class CustomerOrderForm {

    private Map<String, Row> rows = new LinkedHashMap<>();

    /** The total the customer saw on the review; sent with the confirmation only. */
    private BigDecimal reviewedTotal;

    @Getter
    @Setter
    public static class Row {
        private Integer quantity = 0;
        private Set<DishOption> options = EnumSet.noneOf(DishOption.class);
        private AccompanimentPicks accompaniments = new AccompanimentPicks();

        boolean isChosen() {
            return quantity != null && quantity > 0;
        }
    }

    static String key(UUID offeringId, MealSize size) {
        return offeringId + ":" + size.name();
    }

    /** Adds an empty row for every size the customer can order now, keeping rows already filled. */
    void fillRowsFor(CustomerMenu menu) {
        for (CustomerMenu.Offering offering : menu.offerings()) {
            for (CustomerMenu.Choice choice : offering.choices()) {
                if (choice.isAvailable()) {
                    rows.computeIfAbsent(key(offering.id(), choice.size()), k -> new Row());
                }
            }
        }
    }

    /** The rows with a quantity, for the review page to carry over. */
    public Map<String, Row> getChosenRows() {
        Map<String, Row> chosen = new LinkedHashMap<>();
        rows.forEach((key, row) -> {
            if (row != null && row.isChosen()) {
                chosen.put(key, row);
            }
        });
        return chosen;
    }

    @AssertTrue(message = "Escolha pelo menos uma marmita")
    public boolean isAnyChosen() {
        return !getChosenRows().isEmpty();
    }

    /** Validation rule (bean property "rowsValid"): no negative quantity, and every chosen row names a real size. */
    @AssertTrue(message = "Confira as quantidades: use números a partir de 0")
    public boolean isRowsValid() {
        return rows.entrySet().stream().allMatch(entry -> entry.getValue() == null
                || entry.getValue().getQuantity() == null
                || entry.getValue().getQuantity() == 0
                || (entry.getValue().getQuantity() > 0 && parse(entry.getKey()) != null));
    }

    List<OrderLine> toLines() {
        return getChosenRows().entrySet().stream()
                .map(entry -> {
                    OrderLine line = parse(entry.getKey());
                    Row row = entry.getValue();
                    return new OrderLine(line.offeringId(), line.size(),
                            row.getOptions() == null ? Set.of() : row.getOptions(), row.getQuantity(),
                            row.getAccompaniments().without(), row.getAccompaniments().extras());
                })
                .toList();
    }

    /** The offering and size of a key, with no quantity yet; null when the key cannot be read. */
    private static OrderLine parse(String key) {
        String[] parts = key == null ? new String[0] : key.split(":");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new OrderLine(UUID.fromString(parts[0]), MealSize.valueOf(parts[1]), Set.of(), 0);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
