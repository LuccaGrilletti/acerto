package br.com.acerto.order;

import br.com.acerto.menu.Accompaniment;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.math.BigDecimal;

/**
 * What an order item changed in the accompaniments of its dish (ADR-0018), copied when the order is
 * placed: one left out has no price, one added has the price charged per meal.
 */
@Embeddable
public record AccompanimentChange(
        @Column(name = "name", nullable = false, length = Accompaniment.NAME_MAX_LENGTH) String name,
        @Column(name = "price", precision = 10, scale = 2) BigDecimal price) {

    public boolean added() {
        return price != null;
    }

    /** "Sem batata palha" or "Com queijo ralado". */
    public String label() {
        return (added() ? "Com " : "Sem ") + Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }
}
