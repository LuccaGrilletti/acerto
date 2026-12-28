package br.com.acerto.payment;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OnlinePaymentTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 28, 10, 0);
    private static final Duration VALIDITY = Duration.ofMinutes(30);
    private static final LocalDateTime EXPIRY = NOW.plus(VALIDITY);
    private static final Receipt RECEIPT = new Receipt(new BigDecimal("20"), "E1", NOW.plusMinutes(2));

    private static OnlinePayment pix() {
        return OnlinePayment.pix(UUID.randomUUID(), new BigDecimal("20"), NOW, VALIDITY);
    }

    @Test
    @DisplayName("A new Pix is open, expires after its validity and has an id valid as a Pix txid")
    void startsOpen() {
        OnlinePayment payment = pix();

        assertEquals(OnlinePaymentStatus.CREATED, payment.getStatus());
        assertTrue(payment.isOpen());
        assertEquals(new BigDecimal("20.00"), payment.getAmount());
        assertEquals(EXPIRY, payment.getExpiresAt());
        assertTrue(payment.getProviderId().matches("[a-zA-Z0-9]{26,35}"));
        assertNotEquals(payment.getProviderId(), pix().getProviderId());
    }

    @Test
    @DisplayName("Needs a client, a positive amount and a positive validity")
    void rejectsInvalid() {
        UUID client = UUID.randomUUID();
        assertThrows(IllegalArgumentException.class, () -> OnlinePayment.pix(null, BigDecimal.TEN, NOW, VALIDITY));
        assertThrows(IllegalArgumentException.class, () -> OnlinePayment.pix(client, BigDecimal.ZERO, NOW, VALIDITY));
        assertThrows(IllegalArgumentException.class, () -> OnlinePayment.pix(client, BigDecimal.TEN, NOW, null));
        assertThrows(IllegalArgumentException.class,
                () -> OnlinePayment.pix(client, BigDecimal.TEN, NOW, Duration.ZERO));
    }

    @Test
    @DisplayName("Waits for the customer once the provider accepts it, with the code to pay")
    void accepted() {
        OnlinePayment payment = pix();
        assertThrows(IllegalArgumentException.class, () -> payment.accepted(" "));

        payment.accepted("code");
        payment.accepted("another");

        assertEquals(OnlinePaymentStatus.PENDING, payment.getStatus());
        assertEquals("code", payment.getPixCode());
    }

    @Test
    @DisplayName("A refusal closes it, but not after it was accepted")
    void refused() {
        OnlinePayment refused = pix();
        refused.refused();
        assertEquals(OnlinePaymentStatus.FAILED, refused.getStatus());
        assertFalse(refused.isOpen());

        OnlinePayment accepted = pix();
        accepted.accepted("code");
        accepted.refused();
        assertEquals(OnlinePaymentStatus.PENDING, accepted.getStatus());
    }

    @Test
    @DisplayName("Expires only when its time is over")
    void expires() {
        OnlinePayment payment = pix();
        payment.accepted("code");
        assertThrows(IllegalStateException.class, () -> payment.expire(EXPIRY.minusNanos(1)));

        payment.expire(EXPIRY);

        assertEquals(OnlinePaymentStatus.EXPIRED, payment.getStatus());
    }

    @Test
    @DisplayName("Money that arrives after it expired still counts, and paid is final")
    void confirmedAfterExpiring() {
        OnlinePayment payment = pix();
        payment.accepted("code");
        payment.expire(EXPIRY);
        UUID entry = UUID.randomUUID();
        assertThrows(IllegalArgumentException.class, () -> payment.confirmed(RECEIPT, null));

        payment.confirmed(RECEIPT, entry);

        assertTrue(payment.isPaid());
        assertEquals(entry, payment.getAccountEntryId());
        assertEquals(new BigDecimal("20.00"), payment.getReceivedAmount());
        assertThrows(IllegalStateException.class, () -> payment.confirmed(RECEIPT, UUID.randomUUID()));
        payment.expire(EXPIRY);
        payment.refused();
        assertTrue(payment.isPaid());
    }

    @Test
    @DisplayName("A receipt needs money and a time")
    void receiptIsComplete() {
        assertThrows(IllegalArgumentException.class, () -> new Receipt(BigDecimal.ZERO, "E1", NOW));
        assertThrows(IllegalArgumentException.class, () -> new Receipt(BigDecimal.TEN, "E1", null));
    }

    @Test
    @DisplayName("Settings refuse a validity or a limit that would block every payment")
    void settingsAreChecked() {
        var none = PaymentSettings.Provider.NONE;
        assertThrows(IllegalArgumentException.class, () -> new PaymentSettings(none, Duration.ZERO, 3));
        assertThrows(IllegalArgumentException.class, () -> new PaymentSettings(none, Duration.ofMinutes(-1), 3));
        assertThrows(IllegalArgumentException.class, () -> new PaymentSettings(none, VALIDITY, 0));
        assertFalse(new PaymentSettings(none, VALIDITY, 3).enabled());
    }
}
