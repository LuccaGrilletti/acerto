package br.com.acerto.browser;

import br.com.acerto.MutableClock;
import br.com.acerto.payment.OnlinePaymentJob;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/** A customer pays part of the balance with the fake provider, without anyone recording it by hand. */
class CustomerPaymentBrowserTest extends BrowserTest {

    @Autowired
    private OnlinePaymentJob job;

    @Autowired
    private MutableClock clock;

    @Test
    @DisplayName("The page of a Pix updates by itself once the payment is confirmed, and the balance goes down")
    void paysPartOfTheBalance() {
        publishMenu();
        logIn(CUSTOMER);
        page.navigate("/client/order/" + MONDAY);
        page.getByLabel("Quantidade").first().fill("1");
        button("Revisar pedido").click();
        button("Confirmar pedido").click();
        assertThat(page.getByRole(AriaRole.STATUS)).containsText("R$ 20,00");

        page.navigate("/client");
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Pagar com Pix")).click();
        page.getByLabel("Quanto você quer pagar").fill("8.00");
        button("Gerar código Pix").click();
        assertThat(page.getByLabel("Pix copia e cola")).hasValue(Pattern.compile("PIX-DE-TESTE-\\w+"));
        assertThat(page.getByRole(AriaRole.STATUS)).containsText("Aguardando o pagamento");

        LocalDateTime before = LocalDateTime.now(clock);
        try {
            clock.set(before.plusSeconds(10));
            job.checkOpen();
            // No click and no reload here: the page's script notices.
            assertThat(page.getByRole(AriaRole.STATUS)).containsText("Recebemos R$ 8,00");
        } finally {
            clock.set(before);
        }

        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Ver extrato")).click();
        assertThat(page.locator(".balance")).containsText("R$ 12,00");
        assertThat(page.locator("tbody")).containsText("Pagamento (PIX)");
    }
}
