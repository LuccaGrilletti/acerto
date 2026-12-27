package br.com.acerto.order;

import br.com.acerto.menu.Accompaniment;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AccompanimentPicksTest {

    private static final Accompaniment FRIES = new Accompaniment("Batata palha", null);
    private static final Accompaniment CHEESE = new Accompaniment("Queijo", new BigDecimal("3"));

    @Test
    @DisplayName("A new row starts with what comes with the dish and no extras")
    void startsWithTheDish() {
        AccompanimentPicks picks = new AccompanimentPicks();

        assertTrue(picks.has(FRIES));
        assertFalse(picks.has(CHEESE));
        assertTrue(picks.without().isEmpty());
        assertTrue(picks.extras().isEmpty());
    }

    @Test
    @DisplayName("Only what was on the screen can be left out")
    void leavesOutOnlyWhatWasShown() {
        AccompanimentPicks picks = new AccompanimentPicks();
        picks.setShown(Set.of("Batata palha"));
        picks.setChosen(Set.of("Queijo"));

        assertEquals(Set.of("Batata palha"), picks.without());
        assertEquals(Set.of("Queijo"), picks.extras());
        assertFalse(picks.has(FRIES));
        assertTrue(picks.has(CHEESE));
        assertTrue(picks.has(new Accompaniment("Salada", null)), "added to the dish after the form was drawn");
    }
}
