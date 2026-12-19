package br.com.acerto.clientarea;

import java.math.BigDecimal;

/** What the customer sees first: who they are and where their account stands. */
public record ClientHome(String clientName, BigDecimal balance) {

    public boolean owes() {
        return balance.signum() > 0;
    }

    public boolean hasCredit() {
        return balance.signum() < 0;
    }
}
