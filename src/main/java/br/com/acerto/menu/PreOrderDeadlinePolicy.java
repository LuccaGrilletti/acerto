package br.com.acerto.menu;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * When pre-orders for a day close. Defaults to 23:59 of the previous day and is changed in
 * configuration ({@code acerto.menu.pre-order.*}), not in code. The computed deadline is stored
 * on each offering, so changing the policy never moves deadlines already announced.
 */
@ConfigurationProperties("acerto.menu.pre-order")
public record PreOrderDeadlinePolicy(
        @DefaultValue("1") int daysBefore,
        @DefaultValue("23:59") LocalTime closingTime) {

    public PreOrderDeadlinePolicy {
        if (daysBefore < 0) {
            throw new IllegalArgumentException("daysBefore must not be negative");
        }
        if (closingTime == null) {
            throw new IllegalArgumentException("closingTime is required");
        }
    }

    public LocalDateTime deadlineFor(LocalDate day) {
        return day.minusDays(daysBefore).atTime(closingTime);
    }
}
