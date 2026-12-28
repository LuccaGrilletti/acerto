package br.com.acerto.payment;

public class OnlinePaymentRuleException extends RuntimeException {

    private final OnlinePaymentRule rule;

    public OnlinePaymentRuleException(OnlinePaymentRule rule) {
        super(rule.name());
        this.rule = rule;
    }

    public OnlinePaymentRule getRule() {
        return rule;
    }
}
