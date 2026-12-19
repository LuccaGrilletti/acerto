package br.com.acerto.menu;

public class MenuRuleException extends RuntimeException {

    private final MenuRule rule;

    public MenuRuleException(MenuRule rule) {
        super(rule.name());
        this.rule = rule;
    }

    public MenuRule getRule() {
        return rule;
    }
}
