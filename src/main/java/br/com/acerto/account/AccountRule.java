package br.com.acerto.account;

/**
 * Business rules of the client account, each with the message shown to the admin when broken.
 */
public enum AccountRule {

    PAYMENT_DATE_IN_FUTURE("A data do pagamento não pode estar no futuro"),
    REASON_REQUIRED("Informe o motivo"),
    ALREADY_REVERSED("Este lançamento já foi cancelado"),
    ONLY_CHARGES_AND_DISCOUNTS_REVERSIBLE("Só cobranças e descontos são cancelados; pagamentos ficam como crédito"),
    DISCOUNT_EXCEEDS_DEBT("O desconto não pode ser maior do que o cliente deve");

    private final String message;

    AccountRule(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
