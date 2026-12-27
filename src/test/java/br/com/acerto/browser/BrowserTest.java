package br.com.acerto.browser;

import br.com.acerto.MutableClock;
import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.auth.Role;
import br.com.acerto.client.ClientService;
import br.com.acerto.menu.Accompaniment;
import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.DishService;
import br.com.acerto.menu.WeeklyMenuService;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.ColorScheme;
import com.microsoft.playwright.options.ReducedMotion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.TestSecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Base of the browser tests: the whole application on a random port, used through Chrome at phone
 * size. They cover what the other tests cannot see: the page's script, and pages working together.
 * Rules stay in the unit and integration tests.
 *
 * <p>Uses the Chrome installed on the machine, so nothing is downloaded. Any script error or
 * request refused by the content security policy fails the test.
 */
@Tag("browser")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, BrowserTest.Clocks.class})
abstract class BrowserTest {

    static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    static final String ADMIN = "admin@example.com";
    static final String CUSTOMER = "jane@example.com";

    private static final String PASSWORD = "correct horse battery";

    /** Saturday morning, when both sale modes take orders for Monday. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(MONDAY.minusDays(2).atTime(10, 0), ZoneId.of("America/Sao_Paulo"));
        }
    }

    private static Playwright playwright;
    private static Browser browser;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ClientService clientService;

    @Autowired
    DishService dishService;

    @Autowired
    WeeklyMenuService menuService;

    private final List<String> pageErrors = new ArrayList<>();
    private BrowserContext context;
    Page page;

    @BeforeAll
    static void startBrowser() {
        playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome"));
    }

    @AfterAll
    static void stopBrowser() {
        if (playwright != null) {
            playwright.close();
        }
    }

    @BeforeEach
    void setUpDataAndPage() {
        jdbc.execute("TRUNCATE clients, weekly_menus, dishes, users CASCADE");
        TestSecurityContextHolder.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("admin", null,
                List.of(new SimpleGrantedAuthority(Role.ADMIN.authority()))));
        saveUser(ADMIN, Role.ADMIN, null);
        saveUser(CUSTOMER, Role.CLIENT, clientService.register("Jane Doe", "11999990000").getId());
        openPage();
    }

    @AfterEach
    void closePage() {
        TestSecurityContextHolder.clearContext();
        context.close();
        assertEquals(List.of(), pageErrors, "Errors in the browser console");
    }

    private void saveUser(String email, Role role, UUID clientId) {
        jdbc.update("INSERT INTO users (id, email, password_hash, role, client_id) VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), email, passwordEncoder.encode(PASSWORD), role.name(), clientId);
    }

    /** A new browser profile, logged out, replacing the current page. */
    void openPage() {
        if (context != null) {
            context.close();
        }
        context = browser.newContext(new Browser.NewContextOptions()
                .setBaseURL("http://localhost:" + port)
                .setLocale("pt-BR")
                .setViewportSize(390, 844)
                .setColorScheme(ColorScheme.LIGHT)
                // Colours are checked as they end up, not halfway through a transition.
                .setReducedMotion(ReducedMotion.REDUCE));
        context.setDefaultTimeout(10_000);
        page = context.newPage();
        page.onPageError(pageErrors::add);
        page.onConsoleMessage(message -> {
            if ("error".equals(message.type())) {
                pageErrors.add(message.text());
            }
        });
    }

    void logIn(String email) {
        page.navigate("/login");
        page.getByLabel("E-mail").fill(email);
        page.getByLabel("Senha").fill(PASSWORD);
        button("Entrar").click();
        page.waitForURL(url -> !url.contains("/login"));
    }

    /**
     * Publishes Monday's menu: "Nhoque" (G R$ 25,00; options; "Queijo" included, "Batata palha" for
     * R$ 3,00) and "Panqueca" (no options, no accompaniments), 10 meals of each size. Returns its id.
     */
    UUID publishMenu() {
        UUID nhoque = dishService.register("Nhoque", "Ao sugo", new BigDecimal("20.00"), new BigDecimal("25.00"),
                Set.of(DishOption.values()), List.of(new Accompaniment("Queijo", null),
                        new Accompaniment("Batata palha", new BigDecimal("3.00")))).getId();
        UUID panqueca = dishService.register("Panqueca", null, new BigDecimal("18.00"), new BigDecimal("22.00"),
                Set.of()).getId();
        UUID menu = menuService.createForWeekOf(MONDAY).getId();
        menuService.addStockOffering(menu, MONDAY, nhoque, 10, 10);
        menuService.addStockOffering(menu, MONDAY, panqueca, 10, 10);
        menuService.publish(menu);
        return menu;
    }

    Locator button(String name) {
        return page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName(name).setExact(true));
    }
}
