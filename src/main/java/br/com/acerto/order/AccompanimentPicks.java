package br.com.acerto.order;

import br.com.acerto.menu.Accompaniment;
import lombok.Getter;
import lombok.Setter;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The accompaniment boxes of one row of an order form. Browsers send only the checked boxes, so the
 * form also sends what came with the dish when it was drawn ({@code shown}). What was shown and is
 * not chosen was left out by the customer; an accompaniment added to the dish meanwhile was not.
 */
@Getter
@Setter
public class AccompanimentPicks {

    /** Names that came with the dish on the screen. */
    private Set<String> shown = new LinkedHashSet<>();
    /** Names with the box checked. */
    private Set<String> chosen = new LinkedHashSet<>();

    /** The same choices as an order already placed. */
    static AccompanimentPicks of(OrderItem item) {
        AccompanimentPicks picks = new AccompanimentPicks();
        item.getAccompaniments().forEach(change -> (change.added() ? picks.chosen : picks.shown).add(change.name()));
        return picks;
    }

    /** Whether the box starts checked: what comes with the dish does, unless it was left out. */
    public boolean has(Accompaniment accompaniment) {
        return chosen.contains(accompaniment.name())
                || (accompaniment.included() && !shown.contains(accompaniment.name()));
    }

    public Set<String> without() {
        return minus(shown, chosen);
    }

    public Set<String> extras() {
        return minus(chosen, shown);
    }

    private static Set<String> minus(Set<String> names, Set<String> others) {
        return names.stream().filter(name -> !others.contains(name)).collect(Collectors.toCollection(HashSet::new));
    }
}
