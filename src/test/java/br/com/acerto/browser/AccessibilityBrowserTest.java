package br.com.acerto.browser;

import com.deque.html.axecore.playwright.AxeBuilder;
import com.deque.html.axecore.results.AxeResults;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.ColorScheme;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Checks the pages with axe against WCAG 2.1 A and AA: every rule in light mode, then the contrast
 * again in dark mode, the only thing the colour scheme changes. It finds what a
 * machine can judge, such as contrast, labels and roles; it does not replace trying a screen reader.
 */
class AccessibilityBrowserTest extends BrowserTest {

    private static final List<String> RULES = List.of("wcag2a", "wcag2aa", "wcag21a", "wcag21aa");

    private final List<String> violations = new ArrayList<>();

    @Test
    @DisplayName("Pages have no accessibility violations")
    void pagesHaveNoViolations() {
        UUID menu = publishMenu();

        check("/login");

        logIn(CUSTOMER);
        check("/client");
        check("/client/order");
        check("/client/order/" + MONDAY);
        page.getByLabel("Quantidade").first().fill("1");
        button("Revisar pedido").click();
        checkCurrentPage("order review");
        button("Confirmar pedido").click();
        checkCurrentPage("/client/orders");
        check("/client/statement");
        check("/client/payments");
        button("Gerar código Pix").click();
        checkCurrentPage("Pix payment");
        check("/password");

        openPage();
        logIn(ADMIN);
        check("/admin/orders?date=" + MONDAY);
        check("/admin/orders/new?date=" + MONDAY);
        check("/admin/orders/unsettled");
        check("/admin/menus");
        check("/admin/menus/" + menu);
        page.locator("[data-opens-dialog]").first().click();
        checkCurrentPage("add dish dialog");
        check("/admin/menus/" + menu + "/clearance");
        check("/admin/accounts");
        page.locator("main a").first().click();
        checkCurrentPage("client account");
        check("/admin/clients");
        check("/admin/clients/new");
        check("/admin/dishes");
        check("/admin/dishes/new");

        assertEquals(List.of(), violations, () -> String.join("\n", violations));
    }

    private void check(String path) {
        page.navigate(path);
        checkCurrentPage(path);
    }

    private void checkCurrentPage(String name) {
        page.waitForLoadState();
        collect(name, new AxeBuilder(page).withTags(RULES).analyze());
        page.emulateMedia(new Page.EmulateMediaOptions().setColorScheme(ColorScheme.DARK));
        collect(name + " (dark)", new AxeBuilder(page).withRules(List.of("color-contrast")).analyze());
        page.emulateMedia(new Page.EmulateMediaOptions().setColorScheme(ColorScheme.LIGHT));
    }

    private void collect(String name, AxeResults results) {
        results.getViolations().forEach(rule ->
                rule.getNodes().forEach(node -> violations.add("%s: %s (%s) at %s %s".formatted(
                        name, rule.getId(), rule.getHelp(), node.getTarget(), node.getFailureSummary()))));
    }
}
