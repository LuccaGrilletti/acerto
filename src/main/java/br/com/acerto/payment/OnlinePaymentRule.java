package br.com.acerto.payment;

/** Rules for starting an online payment, each with the message shown to the customer when broken. */
public enum OnlinePaymentRule {

    UNAVAILABLE("O pagamento pelo app não está disponível agora"),
    NOTHING_TO_PAY("Sua conta está em dia: não há nada a pagar"),
    AMOUNT_ABOVE_DEBT("O valor não pode ser maior do que você deve"),
    TOO_MANY_OPEN("Você já tem pagamentos aguardando. Pague um deles ou espere o prazo terminar");

    private final String message;

    OnlinePaymentRule(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
