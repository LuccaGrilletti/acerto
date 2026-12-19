package br.com.acerto.order;

import br.com.acerto.account.PaymentMethod;

/**
 * How an order is settled when placed. Paying on the spot is the default; noting it to pay later
 * leaves the charge on the client's account.
 */
public sealed interface Settlement {

    record PayNow(PaymentMethod method) implements Settlement {
        public PayNow {
            if (method == null) {
                throw new IllegalArgumentException("Payment method is required to pay on the spot");
            }
        }
    }

    record PayLater() implements Settlement {
    }

    static Settlement payNow(PaymentMethod method) {
        return new PayNow(method);
    }

    static Settlement payLater() {
        return new PayLater();
    }
}
