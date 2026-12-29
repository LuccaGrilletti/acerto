package br.com.acerto.payment;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pix through Mercado Pago's Orders API (ADR-0020). Error messages carry the HTTP status and
 * Mercado Pago's error codes, never the answer's body, which may repeat the customer's e-mail.
 */
@Component
@ConditionalOnProperty(name = "acerto.payments.provider", havingValue = "mercado-pago")
@Slf4j
class MercadoPagoGateway implements PaymentGateway {

    static final String BASE_URL = "https://api.mercadopago.com";
    /** Together below {@link OnlinePaymentJob#ANSWER_TIME}, so the job does not race the first request. */
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(20);
    /** What Mercado Pago accepts for a Pix. */
    static final Duration MIN_VALIDITY = Duration.ofMinutes(30);
    static final Duration MAX_VALIDITY = Duration.ofDays(30);

    /**
     * Client errors that do not say whether the order exists: timeout, idempotency key used or locked,
     * too many requests.
     */
    private static final Set<Integer> UNCLEAR = Set.of(408, 409, 423, 429);

    private final RestClient http;
    private final Clock clock;

    @Autowired
    MercadoPagoGateway(MercadoPagoSettings credentials, PaymentSettings settings, Clock clock) {
        this(BASE_URL, READ_TIMEOUT, credentials, settings, clock);
    }

    MercadoPagoGateway(String baseUrl, Duration readTimeout, MercadoPagoSettings credentials,
                       PaymentSettings settings, Clock clock) {
        if (credentials.accessToken() == null || credentials.accessToken().isBlank()) {
            throw new IllegalStateException("acerto.payments.mercado-pago.access-token is required");
        }
        Duration validity = settings.pixValidity();
        if (validity.compareTo(MIN_VALIDITY) < 0 || validity.compareTo(MAX_VALIDITY) > 0) {
            throw new IllegalStateException("Mercado Pago needs acerto.payments.pix-validity from 30m to 30d");
        }
        var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        requests.setReadTimeout(readTimeout);
        this.http = RestClient.builder()
                .requestFactory(requests)
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + credentials.accessToken().strip())
                .build();
        this.clock = clock;
    }

    @Override
    public ProviderPayment createPix(PixRequest request) {
        MercadoPagoOrder order;
        try {
            order = http.post().uri("/v1/orders")
                    .header("X-Idempotency-Key", request.externalReference())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(MercadoPagoOrder.Creation.pix(request))
                    .retrieve()
                    .body(MercadoPagoOrder.class);
        } catch (RestClientResponseException e) {
            // Includes 402: the order was created, but its payment failed, so there is no code to pay.
            if (e.getStatusCode().is4xxClientError() && !UNCLEAR.contains(e.getStatusCode().value())) {
                throw new PaymentRefusedException(describe(e));
            }
            throw new PaymentUnavailableException(describe(e), e);
        } catch (RestClientException e) {
            throw noAnswer(e);
        }
        ProviderPayment payment = toPayment(order);
        if (payment.pixCode() == null || payment.pixCode().isBlank()) {
            throw new PaymentUnavailableException("Mercado Pago order " + order.id() + " has no Pix code: "
                    + order.status() + "/" + order.statusDetail(), null);
        }
        return payment;
    }

    @Override
    public Optional<ProviderPayment> find(String orderId) {
        try {
            return Optional.of(toPayment(http.get().uri("/v1/orders/{id}", orderId)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(MercadoPagoOrder.class)));
        } catch (RestClientResponseException e) {
            // 404: no such order. 400: not even an order id, such as one from the fake provider.
            if (e.getStatusCode().value() == 404 || e.getStatusCode().value() == 400) {
                return Optional.empty();
            }
            throw new PaymentUnavailableException(describe(e), e);
        } catch (RestClientException e) {
            throw noAnswer(e);
        }
    }

    private ProviderPayment toPayment(MercadoPagoOrder order) {
        if (order == null || order.id() == null || order.payment().isEmpty()) {
            throw new PaymentUnavailableException("Mercado Pago answered without an order or its payment", null);
        }
        MercadoPagoOrder.Payment payment = order.payment().get();
        MercadoPagoOrder.Method method = payment.method();
        return new ProviderPayment(order.id(), method == null ? null : method.qrCode(), receiptOf(order, payment));
    }

    private Optional<Receipt> receiptOf(MercadoPagoOrder order, MercadoPagoOrder.Payment payment) {
        if (!order.accredited()) {
            if ("processed".equals(order.status())) {
                log.warn("Mercado Pago order {} is processed/{}; it is not credited and needs a person",
                        order.id(), order.statusDetail());
            }
            return Optional.empty();
        }
        // Never guess money: without the amount or the time, ask again later.
        if (payment.paidAmount() == null || payment.paidAmount().signum() <= 0 || order.lastUpdatedDate() == null) {
            throw new PaymentUnavailableException("Mercado Pago order " + order.id()
                    + " is paid, but without the amount or the time", null);
        }
        LocalDateTime paidAt = order.lastUpdatedDate().atZoneSameInstant(clock.getZone()).toLocalDateTime();
        String endToEndId = payment.method() == null ? null : payment.method().endToEndId();
        return Optional.of(new Receipt(payment.paidAmount(), endToEndId, paidAt));
    }

    private static PaymentUnavailableException noAnswer(RestClientException e) {
        return new PaymentUnavailableException("No usable answer from Mercado Pago", e);
    }

    private static String describe(RestClientResponseException e) {
        return "Mercado Pago answered " + e.getStatusCode().value() + " " + errorCodes(e);
    }

    private static List<String> errorCodes(RestClientResponseException e) {
        try {
            MercadoPagoOrder.Errors body = e.getResponseBodyAs(MercadoPagoOrder.Errors.class);
            return body == null || body.errors() == null ? List.of()
                    : body.errors().stream().map(MercadoPagoOrder.Error::code).filter(Objects::nonNull).toList();
        } catch (RuntimeException unreadable) {
            return List.of();
        }
    }
}
