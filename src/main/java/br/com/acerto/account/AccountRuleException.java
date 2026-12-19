package br.com.acerto.account;

public class AccountRuleException extends RuntimeException {

    private final AccountRule rule;

    public AccountRuleException(AccountRule rule) {
        super(rule.name());
        this.rule = rule;
    }

    public AccountRule getRule() {
        return rule;
    }
}
