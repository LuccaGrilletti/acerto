package br.com.acerto.menu;

import br.com.acerto.shared.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.math.BigDecimal;

/**
 * Something served with a dish, such as "Batata palha" (ADR-0018). Without a price it comes with the
 * dish and the customer may leave it out; with a price it is an extra the customer may add, charged
 * per meal.
 */
@Embeddable
public record Accompaniment(@Column(name = "name", nullable = false, length = NAME_MAX_LENGTH) String name,
                            @Column(name = "price", precision = 10, scale = 2) BigDecimal price) {

    public static final int NAME_MAX_LENGTH = 60;

    /** Rejects commas: they separate values in a form, and suggest two accompaniments in one name. */
    public Accompaniment {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Accompaniment name is required");
        }
        name = name.strip();
        if (name.length() > NAME_MAX_LENGTH || name.contains(",")) {
            throw new IllegalArgumentException("Accompaniment name is too long or has a comma");
        }
        price = price == null ? null : Money.requirePositive(price, "Accompaniment price");
    }

    /** Whether it comes with the dish, at no extra cost. */
    public boolean included() {
        return price == null;
    }
}
