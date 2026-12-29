package br.com.acerto.payment;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** The parts of Mercado Pago's Orders API that Acerto uses, named as in its reference (ADR-0020). */
record MercadoPagoOrder(
        String id,
        String status,
        @JsonProperty("status_detail") String statusDetail,
        @JsonProperty("last_updated_date") OffsetDateTime lastUpdatedDate,
        Transactions transactions) {

    record Transactions(List<Payment> payments) {
    }

    record Payment(
            @JsonProperty("paid_amount") BigDecimal paidAmount,
            @JsonProperty("payment_method") Method method) {
    }

    record Method(
            @JsonProperty("qr_code") String qrCode,
            @JsonProperty("e2e_id") String endToEndId) {
    }

    /** Paid and not refunded, not even in part. */
    boolean accredited() {
        return "processed".equals(status) && "accredited".equals(statusDetail);
    }

    /** Acerto creates every order with one payment. */
    Optional<Payment> payment() {
        return transactions == null || transactions.payments() == null
                ? Optional.empty()
                : transactions.payments().stream().findFirst();
    }

    /** The body that creates a Pix order. Amounts travel as text with two decimal places. */
    record Creation(
            String type,
            @JsonProperty("processing_mode") String processingMode,
            @JsonProperty("external_reference") String externalReference,
            @JsonProperty("total_amount") String totalAmount,
            Payer payer,
            NewTransactions transactions) {

        static Creation pix(PixRequest request) {
            String amount = request.amount().toPlainString();
            return new Creation("online", "automatic", request.externalReference(), amount,
                    new Payer(request.payerEmail()),
                    new NewTransactions(List.of(new NewPayment(amount, request.validity().toString(),
                            new NewMethod("pix", "bank_transfer")))));
        }
    }

    record Payer(String email) {
    }

    record NewTransactions(List<NewPayment> payments) {
    }

    /** @param expirationTime an ISO 8601 duration, such as PT30M */
    record NewPayment(
            String amount,
            @JsonProperty("expiration_time") String expirationTime,
            @JsonProperty("payment_method") NewMethod method) {
    }

    record NewMethod(String id, String type) {
    }

    /** An error answer. Its shape is not in the reference, so nothing depends on it but the log. */
    record Errors(List<Error> errors) {
    }

    record Error(String code) {
    }
}
