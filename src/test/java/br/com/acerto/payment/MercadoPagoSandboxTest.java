package br.com.acerto.payment;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The gateway against Mercado Pago itself, in its test environment: what {@link MercadoPagoGatewayTest}
 * takes from the documentation, checked. Runs only with {@code ./mvnw test -Pmercado-pago}.
 */
@Tag("mercado-pago")
class MercadoPagoSandboxTest {

    private static final String TOKEN_VARIABLE = "ACERTO_PAYMENTS_MERCADOPAGO_ACCESSTOKEN";
    private static final BigDecimal AMOUNT = new BigDecimal("20.00");
    private static final Clock CLOCK = Clock.system(ZoneId.of("America/Sao_Paulo"));

    private static RestClient http;
    private static MercadoPagoGateway gateway;

    /** A token of a real account would create real payments, so nothing runs before this check. */
    @BeforeAll
    static void requireTestAccount() {
        String token = System.getenv(TOKEN_VARIABLE);
        assertTrue(token != null && !token.isBlank(), TOKEN_VARIABLE + " is required");
        http = RestClient.builder().baseUrl(MercadoPagoGateway.BASE_URL)
                .defaultHeader("Authorization", "Bearer " + token.strip()).build();
        JsonNode tags = http.get().uri("/users/me").retrieve().body(JsonNode.class).path("tags");
        assertTrue(tags.valueStream().anyMatch(tag -> "test_user".equals(tag.asString())),
                "The token must belong to a Mercado Pago test user");

        gateway = new MercadoPagoGateway(new MercadoPagoSettings(token),
                new PaymentSettings(PaymentSettings.Provider.MERCADO_PAGO, Duration.ofMinutes(30), 3), CLOCK);
    }

    private static PixRequest request(String reference, BigDecimal amount, String email) {
        return new PixRequest(reference, amount, email, Duration.ofMinutes(30));
    }

    private static String newReference() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    @ParameterizedTest
    @ValueSource(strings = {"jane@example.com", "jane@testuser.com"})
    @DisplayName("Creates a Pix with only the customer's e-mail, and finds it waiting")
    void createsAndFinds(String email) {
        ProviderPayment created = gateway.createPix(request(newReference(), AMOUNT, email));

        assertTrue(created.pixCode().startsWith("000201"), "Not a Pix code: " + created.pixCode());
        assertTrue(created.pixCode().length() <= 512, "The code must fit online_payments.pix_code");
        assertTrue(created.orderId().length() <= 64, "The id must fit online_payments.provider_order_id");
        ProviderPayment found = gateway.find(created.orderId()).orElseThrow();
        assertEquals(created.orderId(), found.orderId());
        assertEquals(created.pixCode(), found.pixCode());
    }

    @Test
    @DisplayName("Repeating the request returns the same order; the same reference for another amount does not")
    void repeats() {
        String reference = newReference();
        ProviderPayment first = gateway.createPix(request(reference, AMOUNT, "jane@example.com"));

        ProviderPayment repeated = gateway.createPix(request(reference, AMOUNT, "jane@example.com"));

        assertEquals(first.orderId(), repeated.orderId());
        assertEquals(first.pixCode(), repeated.pixCode());
        PixRequest other = request(reference, new BigDecimal("21.00"), "jane@example.com");
        var conflict = assertThrows(PaymentUnavailableException.class, () -> gateway.createPix(other));
        assertTrue(conflict.getMessage().contains("409"), conflict.getMessage());
    }

    @Test
    @DisplayName("A paid order has a receipt with the amount, the end-to-end id and the time")
    void paid() throws InterruptedException {
        LocalDateTime before = LocalDateTime.now(CLOCK).minusMinutes(5);
        // The first name APRO makes the test environment pay it. Acerto never sends a name.
        String orderId = http.post().uri("/v1/orders")
                .header("X-Idempotency-Key", newReference())
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"type": "online", "processing_mode": "automatic", "external_reference": "%s",
                         "total_amount": "20.00", "payer": {"email": "jane@testuser.com", "first_name": "APRO"},
                         "transactions": {"payments": [{"amount": "20.00", "expiration_time": "PT30M",
                           "payment_method": {"id": "pix", "type": "bank_transfer"}}]}}""".formatted(newReference()))
                .retrieve().body(JsonNode.class).path("id").asString();

        Optional<Receipt> receipt = Optional.empty();
        for (int attempt = 0; attempt < 30 && receipt.isEmpty(); attempt++) {
            Thread.sleep(2000);
            receipt = gateway.find(orderId).orElseThrow().receipt();
        }

        Receipt paid = receipt.orElseThrow(() -> new AssertionError("Not paid within a minute: " + orderId));
        assertEquals(AMOUNT, paid.amount());
        assertNotNull(paid.endToEndId());
        assertTrue(paid.endToEndId().length() <= 64, "The id must fit online_payments.end_to_end_id");
        assertTrue(paid.paidAt().isAfter(before) && paid.paidAt().isBefore(LocalDateTime.now(CLOCK).plusMinutes(5)),
                "Not in the business time zone: " + paid.paidAt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ORD01J49MMW3SSBK5PSV3DFR32959", "ORDfake"})
    @DisplayName("An order that does not exist is empty, also with an id from the fake provider")
    void unknownOrder(String orderId) {
        assertTrue(gateway.find(orderId).isEmpty());
    }

    /** The login allows 254 characters, so such a customer cannot pay online. */
    @Test
    @DisplayName("Takes an e-mail of 128 characters and refuses one of 129")
    void longEmail() {
        String longest = "j".repeat(55) + "@" + "e".repeat(60) + ".example.com";
        assertEquals(128, longest.length());
        assertNotNull(gateway.createPix(request(newReference(), AMOUNT, longest)).pixCode());

        var refusal = assertThrows(PaymentRefusedException.class,
                () -> gateway.createPix(request(newReference(), AMOUNT, "j" + longest)));

        assertEquals("Mercado Pago answered 400 [property_value]", refusal.getMessage());
    }
}
