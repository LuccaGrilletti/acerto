package br.com.acerto.browser;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/** A customer's way from the login to an order noted on the account. */
class CustomerOrderBrowserTest extends BrowserTest {

    @Test
    @DisplayName("A wrong password is refused; the right one leads to an order with its options and extras")
    void ordersFromTheMenu() {
        publishMenu();

        page.navigate("/login");
        page.getByLabel("E-mail").fill(CUSTOMER);
        page.getByLabel("Senha").fill("not the password");
        button("Entrar").click();
        assertThat(page.getByRole(AriaRole.ALERT)).hasText("E-mail ou senha inválidos.");

        logIn(CUSTOMER);
        page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Pedir").setExact(true)).click();
        page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("segunda-feira")).click();

        Locator large = page.locator("article").filter(new Locator.FilterOptions().setHasText("Nhoque"))
                .getByRole(AriaRole.GROUP, new Locator.GetByRoleOptions().setName("Tamanho G"));
        large.getByLabel("Quantidade").fill("2");
        large.getByLabel("Queijo").uncheck();
        large.getByLabel("Batata palha").check();
        // The options exclude each other: the script clears the first one.
        large.getByLabel("Sem feijão").check();
        large.getByLabel("Só prato principal").check();
        assertThat(large.getByLabel("Sem feijão")).not().isChecked();

        button("Revisar pedido").click();
        assertThat(page.locator("tbody")).containsText("2x Nhoque G");
        assertThat(page.locator("tbody")).containsText("Só prato principal");
        assertThat(page.locator("tfoot")).containsText("R$ 56,00");

        button("Confirmar pedido").click();
        assertThat(page.getByRole(AriaRole.STATUS)).containsText("anotado na sua conta");
        assertThat(page.locator("article")).containsText("2x Nhoque G");
        assertThat(page.locator("article")).containsText("Aguardando retirada");
    }
}
