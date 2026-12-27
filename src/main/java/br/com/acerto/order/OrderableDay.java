package br.com.acerto.order;

import java.time.LocalDate;
import java.util.List;

/** A day the customer can order for, with the dishes still taking orders, by name. */
public record OrderableDay(LocalDate date, List<DayDish> dishes) {

    /** A sold out dish stays on the list, so the customer knows before opening the day. */
    public record DayDish(String name, boolean soldOut) {
    }
}
