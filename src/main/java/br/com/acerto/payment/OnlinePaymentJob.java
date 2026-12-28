package br.com.acerto.payment;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Asks the provider about payments on a timer (ADR-0019), so none depends on a notification arriving.
 * One payment failing does not stop the others; it is tried again on the next run.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OnlinePaymentJob {

    /** Longer than a call to the provider may take. */
    static final Duration ANSWER_TIME = Duration.ofMinutes(1);
    /** How long an expired payment is still asked about, for a Pix that settled at the last moment. */
    static final Duration LATE_PAYMENTS = Duration.ofDays(1);

    private final OnlinePaymentRepository payments;
    private final OnlinePaymentChecker checker;
    private final PaymentSettings settings;
    private final Clock clock;

    @Scheduled(initialDelayString = "${acerto.payments.check-interval}",
            fixedDelayString = "${acerto.payments.check-interval}")
    public void checkOpen() {
        if (settings.enabled()) {
            checkAll(payments.findIdsToCheck(LocalDateTime.now(clock).minus(ANSWER_TIME)));
        }
    }

    @Scheduled(initialDelayString = "${acerto.payments.late-check-interval}",
            fixedDelayString = "${acerto.payments.late-check-interval}")
    public void checkExpired() {
        if (settings.enabled()) {
            checkAll(payments.findIdsExpiredSince(LocalDateTime.now(clock).minus(LATE_PAYMENTS)));
        }
    }

    private void checkAll(List<UUID> ids) {
        for (UUID id : ids) {
            try {
                checker.check(id);
            } catch (RuntimeException e) {
                log.warn("Could not check online payment {}", id, e);
            }
        }
    }
}
