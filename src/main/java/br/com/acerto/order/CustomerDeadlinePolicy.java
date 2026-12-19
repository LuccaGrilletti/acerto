package br.com.acerto.order;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * Until when, on the delivery day, a customer may cancel an order or say they picked it up before
 * it goes to the admin's queue (ADR-0012). Defaults to 23:30 and is changed in configuration
 * ({@code acerto.order.customer-deadline}), in business-local time.
 */
@ConfigurationProperties("acerto.order")
public record CustomerDeadlinePolicy(@DefaultValue("23:30") LocalTime customerDeadline) {

    public CustomerDeadlinePolicy {
        if (customerDeadline == null) {
            throw new IllegalArgumentException("customerDeadline is required");
        }
    }

    public LocalDateTime deadlineFor(LocalDate deliveryDay) {
        return deliveryDay.atTime(customerDeadline);
    }

    public boolean isOpen(LocalDate deliveryDay, LocalDateTime now) {
        return now.isBefore(deadlineFor(deliveryDay));
    }

    /** The latest delivery day whose deadline has passed at {@code now}. */
    public LocalDate lastClosedDay(LocalDateTime now) {
        return now.toLocalTime().isBefore(customerDeadline) ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    }
}
