package br.com.acerto.payment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A provider that exists only in memory, for development and tests. Like Efí's test environment, it
 * confirms payments of up to R$ 10 by itself, here after a few seconds; larger ones are never paid.
 * No money moves, so production refuses it at startup.
 */
@Component
@ConditionalOnProperty(name = "acerto.payments.provider", havingValue = "fake")
class FakePaymentGateway implements PaymentGateway {

    static final BigDecimal CONFIRMED_UP_TO = new BigDecimal("10.00");
    static final Duration CONFIRMED_AFTER = Duration.ofSeconds(5);

    private final Map<String, Pix> payments = new ConcurrentHashMap<>();
    private final Clock clock;

    FakePaymentGateway(Clock clock) {
        this.clock = clock;
    }

    private record Pix(BigDecimal amount, LocalDateTime createdAt) {
    }

    @Override
    public ProviderPayment createPix(String providerId, BigDecimal amount, Duration validity) {
        payments.putIfAbsent(providerId, new Pix(amount, LocalDateTime.now(clock)));
        return find(providerId).orElseThrow();
    }

    @Override
    public Optional<ProviderPayment> find(String providerId) {
        return Optional.ofNullable(payments.get(providerId))
                .map(pix -> new ProviderPayment("PIX-DE-TESTE-" + providerId, receiptOf(providerId, pix)));
    }

    private Optional<Receipt> receiptOf(String providerId, Pix pix) {
        LocalDateTime paidAt = pix.createdAt().plus(CONFIRMED_AFTER);
        boolean paid = pix.amount().compareTo(CONFIRMED_UP_TO) <= 0 && !LocalDateTime.now(clock).isBefore(paidAt);
        return paid ? Optional.of(new Receipt(pix.amount(), "E" + providerId, paidAt)) : Optional.empty();
    }
}
