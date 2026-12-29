package br.com.acerto.payment;

import br.com.acerto.MutableClock;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

/** The gateway against a local HTTP server that answers as Mercado Pago's reference describes. */
class MercadoPagoGatewayTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 29, 10, 0);
    private static final Duration VALIDITY = Duration.ofMinutes(30);
    private static final String EMAIL = "jane@example.com";
    private static final PixRequest REQUEST = new PixRequest("ref1", new BigDecimal("20.00"), EMAIL, VALIDITY);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String WAITING = """
            {"id": "ORD01", "type": "online", "status": "action_required", "status_detail": "waiting_transfer",
             "external_reference": "ref1", "total_amount": "20.00",
             "last_updated_date": "2026-12-29T13:00:00.123Z",
             "transactions": {"payments": [{"id": "PAY01", "amount": "20.00", "status": "action_required",
               "payment_method": {"id": "pix", "type": "bank_transfer", "qr_code": "the-pix-code"}}]}}""";

    private HttpServer server;
    private int status = 200;
    private String answer = WAITING;
    private long delayMillis;
    private String method;
    private String path;
    private String authorization;
    private String idempotencyKey;
    private String body;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            method = exchange.getRequestMethod();
            path = exchange.getRequestURI().getPath();
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            idempotencyKey = exchange.getRequestHeaders().getFirst("X-Idempotency-Key");
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private MercadoPagoGateway gateway() {
        return gateway("token", VALIDITY, Duration.ofSeconds(10));
    }

    private MercadoPagoGateway gateway(String token, Duration validity, Duration readTimeout) {
        return new MercadoPagoGateway("http://localhost:" + server.getAddress().getPort(), readTimeout,
                new MercadoPagoSettings(token),
                new PaymentSettings(PaymentSettings.Provider.MERCADO_PAGO, validity, 3),
                new MutableClock(NOW, ZoneId.of("America/Sao_Paulo")));
    }

    private static String processed(String detail, String paidAmount, String updated) {
        return """
                {"id": "ORD01", "status": "processed", "status_detail": "%s", "last_updated_date": %s,
                 "transactions": {"payments": [{"id": "PAY01", "amount": "20.00", "paid_amount": %s,
                   "payment_method": {"id": "pix", "qr_code": "the-pix-code", "e2e_id": "E123"}}]}}"""
                .formatted(detail, updated, paidAmount);
    }

    @Test
    @DisplayName("Creates the order with the reference as idempotency key and only the e-mail of the customer")
    void createsOrder() {
        status = 201;

        ProviderPayment created = gateway().createPix(REQUEST);

        assertEquals("ORD01", created.orderId());
        assertEquals("the-pix-code", created.pixCode());
        assertTrue(created.receipt().isEmpty());
        assertEquals("POST", method);
        assertEquals("/v1/orders", path);
        assertEquals("Bearer token", authorization);
        assertEquals("ref1", idempotencyKey);
        assertEquals(JSON.readTree("""
                {"type": "online", "processing_mode": "automatic", "external_reference": "ref1",
                 "total_amount": "20.00", "payer": {"email": "jane@example.com"},
                 "transactions": {"payments": [{"amount": "20.00", "expiration_time": "PT30M",
                   "payment_method": {"id": "pix", "type": "bank_transfer"}}]}}"""), JSON.readTree(body));
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 402, 403, 422})
    @DisplayName("A clear no is a refusal, with the error code but not the e-mail in the message")
    void refused(int code) {
        status = code;
        answer = "{\"errors\": [{\"code\": \"property_value\", \"message\": \"bad " + EMAIL + "\"}]}";

        var refusal = assertThrows(PaymentRefusedException.class, () -> gateway().createPix(REQUEST));

        assertEquals("Mercado Pago answered " + code + " [property_value]", refusal.getMessage());
    }

    @ParameterizedTest
    @ValueSource(ints = {408, 409, 423, 429, 500, 503})
    @DisplayName("An answer that does not say whether the order exists is no refusal")
    void unclear(int code) {
        status = code;
        answer = "not json";

        assertThrows(PaymentUnavailableException.class, () -> gateway().createPix(REQUEST));
        assertThrows(PaymentUnavailableException.class, () -> gateway().find("ORD01"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "{}", "null", "{\"id\": \"ORD01\"}",
            "{\"id\": \"ORD01\", \"status\": \"processing\", \"transactions\": {\"payments\": [{}]}}"})
    @DisplayName("A created order without a code to pay counts as no answer")
    void unusableAnswer(String unusable) {
        status = 201;
        answer = unusable;

        assertThrows(PaymentUnavailableException.class, () -> gateway().createPix(REQUEST));
    }

    @Test
    @DisplayName("Gives up on a slow answer, or on a server that is not there")
    void noAnswer() {
        delayMillis = 1000;
        MercadoPagoGateway impatient = gateway("token", VALIDITY, Duration.ofMillis(100));
        assertThrows(PaymentUnavailableException.class, () -> impatient.createPix(REQUEST));

        MercadoPagoGateway gateway = gateway();
        server.stop(0);
        assertThrows(PaymentUnavailableException.class, () -> gateway.find("ORD01"));
    }

    @Test
    @DisplayName("A paid order has what was received, the end-to-end id and the time in the business time zone")
    void paid() {
        // Already the 30th in UTC, still the 29th in São Paulo.
        answer = processed("accredited", "\"19.50\"", "\"2026-12-30T01:30:00.045317772Z\"");

        Receipt receipt = gateway().find("ORD01").orElseThrow().receipt().orElseThrow();

        assertEquals("GET", method);
        assertEquals("/v1/orders/ORD01", path);
        assertEquals("Bearer token", authorization);
        assertEquals(new BigDecimal("19.50"), receipt.amount());
        assertEquals("E123", receipt.endToEndId());
        assertEquals(LocalDateTime.of(2026, 12, 29, 22, 30, 0, 45317772), receipt.paidAt());
    }

    @ParameterizedTest
    @CsvSource({"action_required,waiting_transfer", "processing,in_process", "canceled,expired", "failed,failed",
            "refunded,refunded", "charged_back,in_process", "processed,partially_refunded"})
    @DisplayName("In any other state there is no receipt, even with an amount in the answer")
    void notPaid(String orderStatus, String detail) {
        answer = processed(detail, "\"20.00\"", "\"2026-12-29T13:00:00Z\"").replace("processed", orderStatus);

        assertTrue(gateway().find("ORD01").orElseThrow().receipt().isEmpty());
    }

    @ParameterizedTest
    @CsvSource(value = {"null|\"2026-12-29T13:00:00Z\"", "\"0.00\"|\"2026-12-29T13:00:00Z\"", "\"20.00\"|null"},
            delimiter = '|', quoteCharacter = '\'')
    @DisplayName("Paid without the amount or the time is not trusted")
    void incompleteReceipt(String amount, String updated) {
        answer = processed("accredited", amount, updated);

        assertThrows(PaymentUnavailableException.class, () -> gateway().find("ORD01"));
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 404})
    @DisplayName("An order Mercado Pago does not know is empty; a refused credential is not")
    void unknownOrder(int code) {
        status = code;
        assertTrue(gateway().find("ORD99").isEmpty());

        status = 401;
        assertThrows(PaymentUnavailableException.class, () -> gateway().find("ORD99"));
    }

    @Test
    @DisplayName("Does not start without a token or with a validity Mercado Pago refuses, and hides the token")
    void checksSettings() {
        Duration timeout = Duration.ofSeconds(1);
        assertThrows(IllegalStateException.class, () -> gateway(null, VALIDITY, timeout));
        assertThrows(IllegalStateException.class, () -> gateway(" ", VALIDITY, timeout));
        assertThrows(IllegalStateException.class, () -> gateway("token", Duration.ofMinutes(29), timeout));
        assertThrows(IllegalStateException.class, () -> gateway("token", Duration.ofDays(31), timeout));
        assertFalse(new MercadoPagoSettings("secret").toString().contains("secret"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({PaymentSettings.class, MercadoPagoSettings.class})
    @Import({MercadoPagoGateway.class, FakePaymentGateway.class})
    static class Wiring {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }

    @Test
    @DisplayName("Is the only gateway when configured, and stops the startup without a token")
    void chosenByConfiguration() {
        var app = new ApplicationContextRunner().withUserConfiguration(Wiring.class)
                .withPropertyValues("acerto.payments.provider=mercado-pago");

        app.withPropertyValues("acerto.payments.mercado-pago.access-token=token").run(context ->
                assertInstanceOf(MercadoPagoGateway.class, context.getBean(PaymentGateway.class)));
        app.run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Test
    @DisplayName("Requests end before the job may repeat them")
    void timeoutsFitTheJob() {
        Duration longest = MercadoPagoGateway.CONNECT_TIMEOUT.plus(MercadoPagoGateway.READ_TIMEOUT);
        assertTrue(longest.compareTo(OnlinePaymentJob.ANSWER_TIME) < 0);
    }
}
