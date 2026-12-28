package br.com.acerto.payment;

/** The provider refused the payment for good; trying the same again would not help. */
public class PaymentRefusedException extends RuntimeException {

    public PaymentRefusedException(String message) {
        super(message);
    }
}
