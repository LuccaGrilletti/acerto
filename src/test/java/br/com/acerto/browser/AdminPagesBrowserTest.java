package br.com.acerto.browser;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/** The admin pages whose forms depend on the script. */
class AdminPagesBrowserTest extends BrowserTest {

    @Test
    @DisplayName("A dish gets accompaniments in rows added by the page")
    void registersDishWithAccompaniments() {
        logIn(ADMIN);
        page.navigate("/admin/dishes/new");
        page.getByLabel("Nome").fill("Strogonoff");
        page.getByLabel("Preço P (R$)").fill("20");
        page.getByLabel("Preço G (R$)").fill("25");
        assertThat(button("Adicionar outro")).isHidden();

        page.getByLabel("Sim").check();
        Locator names = page.getByLabel("Acompanhamento", new Page.GetByLabelOptions().setExact(true));
        int rows = names.count();
        button("Adicionar outro").click();
        assertThat(names).hasCount(rows + 1);
        assertThat(names.last()).isFocused();
        names.last().fill("Batata palha");
        button("Salvar").click();

        assertThat(page.getByRole(AriaRole.STATUS)).hasText("Prato cadastrado");
        page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Editar")).click();
        assertThat(names.first()).hasValue("Batata palha");
    }

    @Test
    @DisplayName("The dialog adds a dish to the day of its button, asking quantities only for stock")
    void addsDishToTheDayOfTheButton() {
        publishMenu();
        logIn(ADMIN);
        page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Cardápios")).click();
        page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("21/12")).click();

        Locator tuesday = page.locator("#dia-2026-12-22");
        tuesday.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Adicionar prato")).click();
        Locator dialog = page.getByRole(AriaRole.DIALOG);
        assertThat(dialog).containsText("terça-feira, 22/12");
        button("Cancelar").click();
        assertThat(dialog).isHidden();

        tuesday.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Adicionar prato")).click();
        dialog.getByLabel("Prato").selectOption("Panqueca");
        dialog.getByLabel("Quantidade fixa").check();
        assertThat(dialog.getByLabel("Tamanho P")).isVisible();
        dialog.getByLabel("Por encomenda").check();
        assertThat(dialog.getByLabel("Tamanho P")).isHidden();
        dialog.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Adicionar")).click();

        assertThat(page.getByRole(AriaRole.STATUS)).hasText("Prato adicionado ao cardápio");
        assertThat(tuesday).containsText("Panqueca");
        assertThat(tuesday).containsText("Por encomenda");
    }

    @Test
    @DisplayName("The order form offers only the options and accompaniments of the chosen dish")
    void orderFormFollowsTheChosenDish() {
        publishMenu();
        logIn(ADMIN);
        page.navigate("/admin/orders/new?date=" + MONDAY);

        Locator item = page.locator("[data-order-item]").first();
        Locator dish = item.getByLabel("Prato e tamanho");
        assertThat(item.getByLabel("Sem feijão")).isHidden();

        dish.selectOption(dish.locator("option", new Locator.LocatorOptions().setHasText("Nhoque G"))
                .getAttribute("value"));
        assertThat(item.getByLabel("Batata palha")).isVisible();
        item.getByLabel("Sem feijão").check();

        dish.selectOption(dish.locator("option", new Locator.LocatorOptions().setHasText("Panqueca G"))
                .getAttribute("value"));
        assertThat(item.getByLabel("Batata palha")).isHidden();
        assertThat(item.getByLabel("Sem feijão")).isHidden();
        assertThat(item.getByLabel("Sem feijão")).not().isChecked();

        page.getByLabel("Cliente").selectOption("Jane Doe");
        item.getByLabel("Quantidade").fill("1");
        page.getByLabel("Anotar na conta para pagar depois").check();
        button("Lançar pedido").click();
        assertThat(page.getByRole(AriaRole.STATUS)).hasText(Pattern.compile("Pedido anotado na conta: .*22,00"));
    }

    @Test
    @DisplayName("The account menu closes with Escape and with a click outside")
    void accountMenuCloses() {
        logIn(ADMIN);
        Locator logout = button("Sair");

        page.getByText("Conta", new Page.GetByTextOptions().setExact(true)).click();
        assertThat(logout).isVisible();
        page.keyboard().press("Escape");
        assertThat(logout).isHidden();

        page.getByText("Conta", new Page.GetByTextOptions().setExact(true)).click();
        assertThat(logout).isVisible();
        page.getByRole(AriaRole.HEADING).first().click();
        assertThat(logout).isHidden();
    }
}
