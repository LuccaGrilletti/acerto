package br.com.acerto.order;

public class OrderRuleException extends RuntimeException {

    private final OrderRule rule;
    private final String detail;

    public OrderRuleException(OrderRule rule) {
        this(rule, null);
    }

    /** {@code detail} completes the message, for example which dish ran out. */
    public OrderRuleException(OrderRule rule, String detail) {
        super(detail == null ? rule.name() : rule.name() + ": " + detail);
        this.rule = rule;
        this.detail = detail;
    }

    public OrderRule getRule() {
        return rule;
    }

    /** The message for the admin, with the detail when there is one. */
    public String getUserMessage() {
        return detail == null ? rule.getMessage() : rule.getMessage() + ": " + detail;
    }
}
