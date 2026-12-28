package br.com.acerto.payment;

/** The provider could not be reached or gave no clear answer: what happened there is unknown. */
public class PaymentUnavailableException extends RuntimeException {

    public PaymentUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
