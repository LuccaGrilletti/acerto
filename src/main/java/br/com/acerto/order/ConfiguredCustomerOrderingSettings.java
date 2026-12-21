package br.com.acerto.order;

import org.springframework.stereotype.Component;

/** The rules for customer orders as set in {@code application.yaml}, checked once at startup. */
@Component
class ConfiguredCustomerOrderingSettings implements CustomerOrderingSettings {

    private final CustomerOrderingPolicy policy;

    ConfiguredCustomerOrderingSettings(CustomerOrderingPolicy policy, CustomerDeadlinePolicy deadlines) {
        policy.requireConsistentWith(deadlines);
        this.policy = policy;
    }

    @Override
    public CustomerOrderingPolicy current() {
        return policy;
    }
}
