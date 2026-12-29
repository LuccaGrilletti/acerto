package br.com.acerto.payment;

import br.com.acerto.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class FakePaymentGatewayTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 28, 10, 0);
    private static final Duration VALIDITY = Duration.ofMinutes(30);

    private final MutableClock clock = new MutableClock(NOW, ZoneId.of("America/Sao_Paulo"));
    private final FakePaymentGateway gateway = new FakePaymentGateway(clock);

    private static PixRequest pix(String amount) {
        return new PixRequest("a", new BigDecimal(amount), "jane@example.com", VALIDITY);
    }

    @Test
    @DisplayName("Confirms up to R$ 10 by itself after a few seconds")
    void confirmsSmallAmounts() {
        ProviderPayment created = gateway.createPix(pix("10.00"));
        assertTrue(created.receipt().isEmpty());

        clock.set(NOW.plus(FakePaymentGateway.CONFIRMED_AFTER));

        Receipt receipt = gateway.find(created.orderId()).orElseThrow().receipt().orElseThrow();
        assertEquals(new BigDecimal("10.00"), receipt.amount());
    }

    @Test
    @DisplayName("Never confirms more than R$ 10, and does not know other payments")
    void leavesLargeAmountsUnpaid() {
        String orderId = gateway.createPix(pix("10.01")).orderId();
        clock.set(NOW.plusHours(1));

        assertTrue(gateway.find(orderId).orElseThrow().receipt().isEmpty());
        assertTrue(gateway.find("b").isEmpty());
    }
}
