package br.com.acerto.auth;

import br.com.acerto.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The prod profile behind a reverse proxy, on a real Tomcat, since MockMvc skips the part that reads
 * the forwarded headers. The test plays the proxy: it connects from the loopback address, which is
 * trusted, and appends the visitor's address to X-Forwarded-For as a proxy does. The database
 * settings prod requires are given only to pass its startup check: Testcontainers' connection wins.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ACERTO_DB_URL=jdbc:postgresql://unused/acerto", "ACERTO_DB_USERNAME=unused", "ACERTO_DB_PASSWORD=unused"})
@ActiveProfiles("prod")
@Import(TestcontainersConfiguration.class)
class ReverseProxyIntegrationTest {

    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    private HttpRequest.Builder request(String forwardedFor) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/login"))
                .header("X-Forwarded-For", forwardedFor)
                .header("X-Forwarded-Proto", "https");
    }

    private HttpResponse<String> loginPage(String forwardedFor) throws IOException, InterruptedException {
        return http.send(request(forwardedFor).build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Submits a login that fails and returns where it redirects to. */
    private String failLogin(String email, String forwardedFor) throws IOException, InterruptedException {
        HttpResponse<String> page = loginPage(forwardedFor);
        Matcher csrf = CSRF.matcher(page.body());
        assertTrue(csrf.find(), "login page has a CSRF token");
        String cookie = page.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
        String form = "email=" + encode(email) + "&password=wrong&_csrf=" + encode(csrf.group(1));
        return http.send(request(forwardedFor)
                        .header("Cookie", cookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString())
                .headers().firstValue("Location").orElseThrow();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("Limits the visitor's address, not the proxy's, and forged addresses change nothing")
    void limitsRealAddress() throws Exception {
        String email = "nobody@example.com";
        for (int i = 0; i < 5; i++) {
            // The first address is what a visitor sent to look like someone else each time.
            String location = failLogin(email, "192.0.2." + i + ", 198.51.100.7");
            assertTrue(location.endsWith("/login?error"), location);
        }

        String sameVisitor = failLogin(email, "192.0.2.99, 198.51.100.7");
        assertTrue(sameVisitor.endsWith("/login?throttled"), sameVisitor);
        String anotherVisitor = failLogin(email, "198.51.100.8");
        assertTrue(anotherVisitor.endsWith("/login?error"), anotherVisitor);
    }

    @Test
    @DisplayName("Knows the visitor is on HTTPS: Secure cookie and HSTS")
    void knowsHttps() throws Exception {
        HttpResponse<String> page = loginPage("198.51.100.9");

        assertTrue(page.headers().firstValue("Set-Cookie").orElseThrow().contains("Secure"));
        assertTrue(page.headers().firstValue("Strict-Transport-Security").isPresent());
    }
}
