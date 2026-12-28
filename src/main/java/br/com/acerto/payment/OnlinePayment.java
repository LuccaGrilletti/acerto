package br.com.acerto.payment;

import br.com.acerto.account.PaymentMethod;
import br.com.acerto.shared.Money;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A customer's attempt to pay online (ADR-0019). It is not a ledger entry: it gets one when the
 * provider confirms that the money arrived, and from then on it never changes.
 */
@Entity
@Table(name = "online_payments")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class OnlinePayment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "client_id", nullable = false)
    private UUID clientId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentMethod method;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(name = "provider_id", nullable = false, length = 64)
    private String providerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OnlinePaymentStatus status;

    @Column(name = "pix_code", length = 512)
    private String pixCode;

    @Column(name = "received_amount", precision = 10, scale = 2)
    private BigDecimal receivedAmount;

    @Column(name = "end_to_end_id", length = 64)
    private String endToEndId;

    @Column(name = "account_entry_id")
    private UUID accountEntryId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    /** A Pix to be paid within {@code validity}. Its provider id is 32 letters and digits, a valid Pix txid. */
    public static OnlinePayment pix(UUID clientId, BigDecimal amount, LocalDateTime now, Duration validity) {
        if (clientId == null) {
            throw new IllegalArgumentException("Client is required");
        }
        if (validity == null || validity.isNegative() || validity.isZero()) {
            throw new IllegalArgumentException("Validity must be positive");
        }
        OnlinePayment payment = new OnlinePayment();
        payment.clientId = clientId;
        payment.method = PaymentMethod.PIX;
        payment.amount = Money.requirePositive(amount, "Payment");
        payment.providerId = UUID.randomUUID().toString().replace("-", "");
        payment.status = OnlinePaymentStatus.CREATED;
        payment.createdAt = now;
        payment.expiresAt = now.plus(validity);
        return payment;
    }

    public boolean isPaid() {
        return status == OnlinePaymentStatus.PAID;
    }

    /** Still waiting for the provider or the customer. */
    public boolean isOpen() {
        return status == OnlinePaymentStatus.CREATED || status == OnlinePaymentStatus.PENDING;
    }

    public boolean isPastExpiry(LocalDateTime now) {
        return !now.isBefore(expiresAt);
    }

    /** The provider accepted it. Does nothing if the payment already moved on. */
    void accepted(String pixCode) {
        if (status != OnlinePaymentStatus.CREATED) {
            return;
        }
        if (pixCode == null || pixCode.isBlank()) {
            throw new IllegalArgumentException("Pix code is required");
        }
        this.pixCode = pixCode;
        status = OnlinePaymentStatus.PENDING;
    }

    /** The provider refused to create it. Does nothing if the payment already moved on. */
    void refused() {
        if (status == OnlinePaymentStatus.CREATED) {
            status = OnlinePaymentStatus.FAILED;
        }
    }

    /** Nobody paid in time. Does nothing if the payment already moved on. */
    void expire(LocalDateTime now) {
        if (!isPastExpiry(now)) {
            throw new IllegalStateException("Payment " + id + " has not expired yet");
        }
        if (isOpen()) {
            status = OnlinePaymentStatus.EXPIRED;
        }
    }

    /**
     * The money arrived and is in the ledger as {@code accountEntryId}. Allowed from any state but
     * paid, also after expiring: the provider's word on money wins over our own clock.
     */
    void confirmed(Receipt receipt, UUID accountEntryId) {
        if (isPaid()) {
            throw new IllegalStateException("Payment " + id + " is already confirmed");
        }
        if (accountEntryId == null) {
            throw new IllegalArgumentException("Ledger entry is required");
        }
        receivedAmount = receipt.amount();
        endToEndId = receipt.endToEndId();
        paidAt = receipt.paidAt();
        this.accountEntryId = accountEntryId;
        status = OnlinePaymentStatus.PAID;
    }
}
