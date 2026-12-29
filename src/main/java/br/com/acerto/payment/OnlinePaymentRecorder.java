package br.com.acerto.payment;

import br.com.acerto.account.AccountEntry;
import br.com.acerto.account.ClientAccount;
import br.com.acerto.account.ConfirmedPayments;
import br.com.acerto.client.ClientNotFoundException;
import br.com.acerto.client.ClientRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Every change to an online payment, each in a short transaction of its own (ADR-0019). The provider
 * is never called here: the callers ask it first and pass on what it said.
 */
@Service
@RequiredArgsConstructor
@Slf4j
class OnlinePaymentRecorder {

    static final String LEDGER_DESCRIPTION = "Pago pelo app";

    private final OnlinePaymentRepository payments;
    private final ClientRepository clients;
    private final ClientAccount account;
    private final ConfirmedPayments ledger;
    private final PaymentSettings settings;
    private final Clock clock;

    /** Saves a new Pix within the rules. The client is locked, so two at once cannot both pass the limit. */
    @Transactional
    OnlinePayment open(UUID clientId, String payerEmail, BigDecimal amount) {
        clients.lockById(clientId).orElseThrow(() -> new ClientNotFoundException(clientId));
        LocalDateTime now = LocalDateTime.now(clock);
        OnlinePayment payment = OnlinePayment.pix(clientId, payerEmail, amount, now, settings.pixValidity());
        BigDecimal payable = payable(clientId);
        if (payable.signum() == 0) {
            throw new OnlinePaymentRuleException(OnlinePaymentRule.NOTHING_TO_PAY);
        }
        if (payment.getAmount().compareTo(payable) > 0) {
            throw new OnlinePaymentRuleException(OnlinePaymentRule.AMOUNT_ABOVE_DEBT);
        }
        if (payments.findOpen(clientId, now).size() >= settings.maxOpenPerClient()) {
            throw new OnlinePaymentRuleException(OnlinePaymentRule.TOO_MANY_OPEN);
        }
        return payments.save(payment);
    }

    /**
     * The most a customer may pay now: what they owe. The only place with this limit, because it may
     * change to let customers pay ahead (ADR-0019).
     */
    BigDecimal payable(UUID clientId) {
        return account.balance(clientId).max(BigDecimal.ZERO);
    }

    @Transactional
    OnlinePayment accepted(UUID paymentId, String providerOrderId, String pixCode) {
        OnlinePayment payment = lock(paymentId);
        payment.accepted(providerOrderId, pixCode);
        return payment;
    }

    @Transactional
    OnlinePayment refused(UUID paymentId) {
        OnlinePayment payment = lock(paymentId);
        payment.refused();
        return payment;
    }

    @Transactional
    void expire(UUID paymentId, LocalDateTime now) {
        lock(paymentId).expire(now);
    }

    /**
     * Credits the client with what arrived, once: the row is locked and its status read again, so a
     * second confirmation waits for the first and then finds the payment already paid.
     */
    @Transactional
    void confirm(UUID paymentId, Receipt receipt) {
        OnlinePayment payment = lock(paymentId);
        if (payment.isPaid()) {
            return;
        }
        if (receipt.amount().compareTo(payment.getAmount()) != 0) {
            log.warn("Online payment {} asked for {} but received {}; the ledger gets what was received",
                    paymentId, payment.getAmount(), receipt.amount());
        }
        AccountEntry entry = ledger.record(payment.getClientId(), receipt.amount(), payment.getMethod(),
                paidOn(receipt), LEDGER_DESCRIPTION);
        payment.confirmed(receipt, entry.getId());
        log.info("Online payment {} confirmed", paymentId);
    }

    /** The provider's clock may be ahead of ours around midnight, and the ledger refuses future dates. */
    private LocalDate paidOn(Receipt receipt) {
        LocalDate today = LocalDate.now(clock);
        LocalDate paidOn = receipt.paidAt().toLocalDate();
        return paidOn.isAfter(today) ? today : paidOn;
    }

    private OnlinePayment lock(UUID paymentId) {
        return payments.lockById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown online payment " + paymentId));
    }
}
