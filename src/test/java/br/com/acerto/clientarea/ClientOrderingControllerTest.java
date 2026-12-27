package br.com.acerto.clientarea;

import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.auth.Role;
import br.com.acerto.auth.SecurityConfig;
import br.com.acerto.menu.Dish;
import br.com.acerto.menu.Accompaniment;
import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.SaleMode;
import br.com.acerto.menu.WeeklyMenu;
import br.com.acerto.order.ClientOrders;
import br.com.acerto.order.CustomerMenu;
import br.com.acerto.order.Order;
import br.com.acerto.order.OrderItem;
import br.com.acerto.order.OrderLine;
import br.com.acerto.order.OrderPreview;
import br.com.acerto.order.OrderableDay;
import br.com.acerto.order.OrderRule;
import br.com.acerto.order.OrderRuleException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@WebMvcTest(ClientOrderingController.class)
@Import(SecurityConfig.class)
class ClientOrderingControllerTest {

    private static final UUID JANE_ID = UUID.randomUUID();
    private static final AuthenticatedUser JANE = new AuthenticatedUser(UUID.randomUUID(), JANE_ID,
            "jane@example.com", Role.CLIENT, true, null);
    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final LocalDate TUESDAY = MONDAY.plusDays(1);
    private static final UUID NHOQUE = UUID.randomUUID();
    private static final UUID PANQUECA = UUID.randomUUID();
    private static final UUID LASANHA = UUID.randomUUID();
    private static final String NHOQUE_G = "rows[" + NHOQUE + ":LARGE]";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ClientOrders clientOrders;

    /**
     * Monday: Nhoque G (7 left, R$ 20,00 on promotion from R$ 25,00, allows "Sem feijão"), Panqueca
     * G sold out, Lasanha P closed at 20:00.
     */
    private static CustomerMenu mondayMenu() {
        return new CustomerMenu(MONDAY, List.of(
                new CustomerMenu.Offering(NHOQUE, "Nhoque", "Ao sugo", SaleMode.STOCK,
                        EnumSet.of(DishOption.WITHOUT_BEANS), List.of(new Accompaniment("Queijo ralado", new BigDecimal("3")), new Accompaniment("Manjericão", null)),
                        List.of(new CustomerMenu.Choice(MealSize.LARGE,
                        new BigDecimal("20.00"), new BigDecimal("25.00"), 7L, MONDAY.atTime(20, 0), true))),
                new CustomerMenu.Offering(PANQUECA, "Panqueca", null, SaleMode.STOCK, Set.of(), List.of(),
                        List.of(new CustomerMenu.Choice(MealSize.LARGE, new BigDecimal("22.00"), null, 0L,
                                MONDAY.atTime(20, 0), true))),
                new CustomerMenu.Offering(LASANHA, "Lasanha", null, SaleMode.STOCK, Set.of(), List.of(),
                        List.of(new CustomerMenu.Choice(MealSize.SMALL, new BigDecimal("24.00"), null, 3L,
                                MONDAY.atTime(20, 0), false)))));
    }

    /** Two Nhoque G without beans, R$ 25,00 each. */
    private static OrderPreview preview(BigDecimal balanceAfter) {
        Dish nhoque = Dish.create("Nhoque", null, new BigDecimal("20"), new BigDecimal("25"),
                Set.of(DishOption.WITHOUT_BEANS));
        ReflectionTestUtils.setField(nhoque, "id", UUID.randomUUID());
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        MenuOffering offering = menu.addStockOffering(MONDAY, nhoque, 0, 10);
        ReflectionTestUtils.setField(offering, "id", NHOQUE);
        menu.publish();
        OrderItem item = OrderItem.of(offering, MealSize.LARGE, Set.of(DishOption.WITHOUT_BEANS), 2);
        return new OrderPreview(MONDAY, List.of(item), new BigDecimal("50.00"), balanceAfter,
                MONDAY.atTime(23, 30));
    }

    private static final List<OrderLine> TWO_NHOQUE = List.of(
            new OrderLine(NHOQUE, MealSize.LARGE, Set.of(DishOption.WITHOUT_BEANS), 2));

    @Test
    @DisplayName("Lists the days that take orders with their dishes, or says there are none")
    void listsDays() throws Exception {
        when(clientOrders.orderableDays(JANE_ID)).thenReturn(List.of(
                new OrderableDay(MONDAY, List.of(new OrderableDay.DayDish("Nhoque", true),
                        new OrderableDay.DayDish("Panqueca", false))),
                new OrderableDay(TUESDAY, List.of(new OrderableDay.DayDish("Feijoada", false)))));
        mvc.perform(get("/client/order").with(user(JANE)))
                .andExpect(status().isOk())
                .andExpect(view().name("clientarea/order-days"))
                .andExpect(content().string(containsString("href=\"/client/order/2026-12-21\"")))
                .andExpect(content().string(containsString("terça-feira (22/12)")))
                .andExpect(content().string(containsString("Nhoque (esgotado)</small>")))
                .andExpect(content().string(containsString("Panqueca</small>")))
                .andExpect(content().string(containsString("Feijoada</small>")))
                .andExpect(content().string(containsString("href=\"/client/order\" aria-current=\"page\"")));

        when(clientOrders.orderableDays(JANE_ID)).thenReturn(List.of());
        mvc.perform(get("/client/order").with(user(JANE)))
                .andExpect(content().string(containsString("Nenhum cardápio aberto para pedidos agora")));
    }

    @Test
    @DisplayName("The form shows prices and what is left, with inputs only for what can be ordered")
    void showsForm() throws Exception {
        when(clientOrders.menuFor(JANE_ID, MONDAY)).thenReturn(mondayMenu());

        mvc.perform(get("/client/order/2026-12-21").with(user(JANE)))
                .andExpect(status().isOk())
                .andExpect(view().name("clientarea/order-form"))
                .andExpect(content().string(containsString("segunda-feira, 21/12")))
                .andExpect(content().string(containsString("Ao sugo")))
                .andExpect(content().string(containsString("<del>R$ 25,00</del>")))
                .andExpect(content().string(containsString("<strong>R$ 20,00</strong>")))
                .andExpect(content().string(containsString("Restam 7")))
                .andExpect(content().string(containsString("max=\"7\"")))
                .andExpect(content().string(containsString("name=\"" + NHOQUE_G + ".quantity\"")))
                .andExpect(content().string(containsString("name=\"" + NHOQUE_G + ".options\"")))
                .andExpect(content().string(containsString("Esgotado")))
                .andExpect(content().string(containsString("Pedidos encerrados às 20:00")))
                .andExpect(content().string(not(containsString("rows[" + PANQUECA))))
                .andExpect(content().string(not(containsString("rows[" + LASANHA))))
                .andExpect(content().string(containsString("action=\"/client/order/2026-12-21/review\"")));
    }

    @Test
    @DisplayName("A pre-order shows its deadline instead of what is left")
    void showsPreOrderDeadline() throws Exception {
        when(clientOrders.menuFor(JANE_ID, TUESDAY)).thenReturn(new CustomerMenu(TUESDAY, List.of(
                new CustomerMenu.Offering(LASANHA, "Lasanha", null, SaleMode.PRE_ORDER, Set.of(), List.of(),
                        List.of(new CustomerMenu.Choice(MealSize.LARGE, new BigDecimal("30.00"), null, null,
                                MONDAY.atTime(23, 59), true))))));

        mvc.perform(get("/client/order/2026-12-22").with(user(JANE)))
                .andExpect(content().string(containsString("Encomenda até 21/12 23:59")))
                .andExpect(content().string(not(containsString("max="))));
    }

    @Test
    @DisplayName("A day with nothing left to order shows no review button, and points to the other days")
    void nothingAvailable() throws Exception {
        when(clientOrders.menuFor(JANE_ID, MONDAY)).thenReturn(new CustomerMenu(MONDAY, List.of(
                new CustomerMenu.Offering(NHOQUE, "Nhoque", null, SaleMode.STOCK, Set.of(), List.of(),
                        List.of(new CustomerMenu.Choice(MealSize.LARGE, new BigDecimal("25.00"), null, 5L,
                                MONDAY.atTime(20, 0), false))))));

        mvc.perform(get("/client/order/2026-12-21").with(user(JANE)))
                .andExpect(content().string(containsString("Pedidos encerrados às 20:00")))
                .andExpect(content().string(containsString("Os pedidos para este dia já fecharam ou acabaram.")))
                .andExpect(content().string(not(containsString("Revisar pedido"))));
    }

    @Test
    @DisplayName("Says when a day has no menu")
    void emptyDay() throws Exception {
        when(clientOrders.menuFor(JANE_ID, MONDAY)).thenReturn(new CustomerMenu(MONDAY, List.of()));

        mvc.perform(get("/client/order/2026-12-21").with(user(JANE)))
                .andExpect(content().string(containsString("Não há cardápio para este dia.")))
                .andExpect(content().string(not(containsString("Revisar pedido"))));
    }

    @Test
    @DisplayName("What comes with the dish starts checked, an extra starts unchecked with its price")
    void showsAccompaniments() throws Exception {
        when(clientOrders.menuFor(JANE_ID, MONDAY)).thenReturn(mondayMenu());

        mvc.perform(get("/client/order/2026-12-21").with(user(JANE)))
                .andExpect(content().string(containsString("name=\"" + NHOQUE_G + ".accompaniments.shown\" value=\"Manjericão\"")))
                .andExpect(content().string(containsString(
                        "name=\"" + NHOQUE_G + ".accompaniments.chosen\" value=\"Manjericão\" checked=\"checked\"")))
                .andExpect(content().string(containsString(
                        "name=\"" + NHOQUE_G + ".accompaniments.chosen\" value=\"Queijo ralado\">")))
                .andExpect(content().string(containsString("+ R$ 3,00")));
    }

    @Test
    @DisplayName("Unchecking what was shown leaves it out, checking an extra adds it, and the review carries both")
    void reviewsAccompaniments() throws Exception {
        when(clientOrders.preview(JANE_ID, MONDAY, List.of(new OrderLine(NHOQUE, MealSize.LARGE, Set.of(), 1,
                Set.of("Manjericão"), Set.of("Queijo ralado"))))).thenReturn(preview(BigDecimal.ZERO));

        mvc.perform(post("/client/order/2026-12-21/review").with(user(JANE)).with(csrf())
                        .param(NHOQUE_G + ".quantity", "1")
                        .param(NHOQUE_G + ".accompaniments.shown", "Manjericão")
                        .param(NHOQUE_G + ".accompaniments.chosen", "Queijo ralado"))
                .andExpect(view().name("clientarea/order-review"))
                .andExpect(content().string(containsString("name=\"" + NHOQUE_G + ".accompaniments.shown\" value=\"Manjericão\"")))
                .andExpect(content().string(containsString("name=\"" + NHOQUE_G + ".accompaniments.chosen\" value=\"Queijo ralado\"")));
    }

    @Test
    @DisplayName("Reviewing shows the items, the total and the balance after, carrying the rows over")
    void reviews() throws Exception {
        when(clientOrders.preview(JANE_ID, MONDAY, TWO_NHOQUE)).thenReturn(preview(new BigDecimal("80.00")));

        mvc.perform(post("/client/order/2026-12-21/review").with(user(JANE)).with(csrf())
                        .param(NHOQUE_G + ".quantity", "2")
                        .param(NHOQUE_G + ".options", "WITHOUT_BEANS")
                        .param("rows[" + LASANHA + ":SMALL].quantity", "0"))
                .andExpect(status().isOk())
                .andExpect(view().name("clientarea/order-review"))
                .andExpect(content().string(containsString("2x Nhoque G")))
                .andExpect(content().string(containsString("(Sem feijão)")))
                .andExpect(content().string(containsString("R$ 50,00")))
                .andExpect(content().string(containsString("você vai dever R$ 80,00")))
                .andExpect(content().string(containsString("Você pode cancelar até 21/12 23:30.")))
                .andExpect(content().string(containsString(
                        "<input type=\"hidden\" name=\"" + NHOQUE_G + ".quantity\" value=\"2\">")))
                .andExpect(content().string(containsString(
                        "<input type=\"hidden\" name=\"" + NHOQUE_G + ".options\" value=\"WITHOUT_BEANS\">")))
                .andExpect(content().string(containsString("name=\"reviewedTotal\" value=\"50.00\"")))
                .andExpect(content().string(not(containsString(LASANHA.toString()))))
                .andExpect(content().string(containsString("action=\"/client/order/2026-12-21\"")))
                .andExpect(content().string(containsString("action=\"/client/order/2026-12-21/edit\"")));
        verify(clientOrders, never()).place(any(), any(), any(), any());
    }

    @Test
    @DisplayName("The review tells a customer with credit what is left of it")
    void reviewWithCredit() throws Exception {
        when(clientOrders.preview(JANE_ID, MONDAY, TWO_NHOQUE)).thenReturn(preview(new BigDecimal("-10.00")));

        mvc.perform(post("/client/order/2026-12-21/review").with(user(JANE)).with(csrf())
                        .param(NHOQUE_G + ".quantity", "2")
                        .param(NHOQUE_G + ".options", "WITHOUT_BEANS"))
                .andExpect(content().string(containsString("você ainda fica com crédito de R$ 10,00")));
    }

    @Test
    @DisplayName("Reviewing nothing, or a negative or unreadable row, shows the form again")
    void rejectsInvalidForm() throws Exception {
        when(clientOrders.menuFor(JANE_ID, MONDAY)).thenReturn(mondayMenu());

        mvc.perform(post("/client/order/2026-12-21/review").with(user(JANE)).with(csrf())
                        .param(NHOQUE_G + ".quantity", "0"))
                .andExpect(view().name("clientarea/order-form"))
                .andExpect(content().string(containsString("Escolha pelo menos uma marmita")));
        mvc.perform(post("/client/order/2026-12-21/review").with(user(JANE)).with(csrf())
                        .param(NHOQUE_G + ".quantity", "-1"))
                .andExpect(content().string(containsString("Confira as quantidades")));
        mvc.perform(post("/client/order/2026-12-21/review").with(user(JANE)).with(csrf())
                        .param("rows[nope].quantity", "1"))
                .andExpect(content().string(containsString("Confira as quantidades")));
        verify(clientOrders, never()).preview(any(), any(), any());
    }

    @Test
    @DisplayName("A broken rule on the review shows the form with the reason and the quantities kept")
    void reviewRuleBroken() throws Exception {
        when(clientOrders.menuFor(JANE_ID, MONDAY)).thenReturn(mondayMenu());
        when(clientOrders.preview(any(), any(), any())).thenThrow(
                new OrderRuleException(OrderRule.DEBT_LIMIT_EXCEEDED, "limite de R$ 300,00"));

        mvc.perform(post("/client/order/2026-12-21/review").with(user(JANE)).with(csrf())
                        .param(NHOQUE_G + ".quantity", "2"))
                .andExpect(view().name("clientarea/order-form"))
                .andExpect(content().string(containsString(OrderRule.DEBT_LIMIT_EXCEEDED.getMessage())))
                .andExpect(content().string(containsString("value=\"2\"")));
    }

    @Test
    @DisplayName("\"Alterar\" goes back to the form with the meals already chosen")
    void editsAgain() throws Exception {
        when(clientOrders.menuFor(JANE_ID, MONDAY)).thenReturn(mondayMenu());

        mvc.perform(post("/client/order/2026-12-21/edit").with(user(JANE)).with(csrf())
                        .param(NHOQUE_G + ".quantity", "2")
                        .param(NHOQUE_G + ".options", "WITHOUT_BEANS"))
                .andExpect(view().name("clientarea/order-form"))
                .andExpect(content().string(containsString("value=\"2\"")))
                .andExpect(content().string(containsString("checked=\"checked\"")));
    }

    @Test
    @DisplayName("Confirming places the order with the reviewed total and the client id from the session")
    void places() throws Exception {
        Order order = mock(Order.class);
        when(order.getDeliveryDate()).thenReturn(MONDAY);
        when(order.getTotal()).thenReturn(new BigDecimal("50.00"));
        when(clientOrders.place(eq(JANE_ID), eq(MONDAY), any(), eq(new BigDecimal("50.00")))).thenReturn(order);

        mvc.perform(post("/client/order/2026-12-21").with(user(JANE)).with(csrf())
                        .param(NHOQUE_G + ".quantity", "2")
                        .param(NHOQUE_G + ".options", "WITHOUT_BEANS")
                        .param("reviewedTotal", "50.00"))
                .andExpect(redirectedUrl("/client/orders"))
                .andExpect(flash().attribute("message",
                        "Pedido feito para segunda-feira, 21/12: R$ 50,00, anotado na sua conta."));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OrderLine>> lines = ArgumentCaptor.forClass(List.class);
        verify(clientOrders).place(eq(JANE_ID), eq(MONDAY), lines.capture(), eq(new BigDecimal("50.00")));
        assertEquals(TWO_NHOQUE, lines.getValue());
    }

    @Test
    @DisplayName("A price changed since the review shows the review again with the new total")
    void priceChanged() throws Exception {
        when(clientOrders.place(any(), any(), any(), any()))
                .thenThrow(new OrderRuleException(OrderRule.PRICE_CHANGED));
        when(clientOrders.preview(JANE_ID, MONDAY, TWO_NHOQUE)).thenReturn(preview(new BigDecimal("50.00")));

        mvc.perform(post("/client/order/2026-12-21").with(user(JANE)).with(csrf())
                        .param(NHOQUE_G + ".quantity", "2")
                        .param(NHOQUE_G + ".options", "WITHOUT_BEANS")
                        .param("reviewedTotal", "40.00"))
                .andExpect(view().name("clientarea/order-review"))
                .andExpect(content().string(containsString(OrderRule.PRICE_CHANGED.getMessage())))
                .andExpect(content().string(containsString("name=\"reviewedTotal\" value=\"50.00\"")));
    }

    @Test
    @DisplayName("A broken rule on confirming shows the form with the reason")
    void placeRuleBroken() throws Exception {
        when(clientOrders.menuFor(JANE_ID, MONDAY)).thenReturn(mondayMenu());
        when(clientOrders.place(any(), any(), any(), any()))
                .thenThrow(new OrderRuleException(OrderRule.OUT_OF_STOCK, "Nhoque G (restam 1)"));

        mvc.perform(post("/client/order/2026-12-21").with(user(JANE)).with(csrf())
                        .param(NHOQUE_G + ".quantity", "2")
                        .param("reviewedTotal", "50.00"))
                .andExpect(view().name("clientarea/order-form"))
                .andExpect(content().string(containsString("Nhoque G (restam 1)")));
    }

    @Test
    @DisplayName("A confirmation without a reviewed total goes to the review, never straight to placing")
    void confirmWithoutReview() throws Exception {
        when(clientOrders.preview(JANE_ID, MONDAY, TWO_NHOQUE)).thenReturn(preview(new BigDecimal("50.00")));

        mvc.perform(post("/client/order/2026-12-21").with(user(JANE)).with(csrf())
                        .param(NHOQUE_G + ".quantity", "2")
                        .param(NHOQUE_G + ".options", "WITHOUT_BEANS"))
                .andExpect(view().name("clientarea/order-review"));
        verify(clientOrders, never()).place(any(), any(), any(), any());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("An admin is not a customer")
    void adminForbidden() throws Exception {
        mvc.perform(get("/client/order")).andExpect(status().isForbidden());
        mvc.perform(post("/client/order/2026-12-21").with(csrf()).param(NHOQUE_G + ".quantity", "1")
                .param("reviewedTotal", "25.00")).andExpect(status().isForbidden());
        verify(clientOrders, never()).place(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Needs the CSRF token")
    void requiresCsrf() throws Exception {
        mvc.perform(post("/client/order/2026-12-21").with(user(JANE)).param(NHOQUE_G + ".quantity", "1")
                .param("reviewedTotal", "25.00")).andExpect(status().isForbidden());
        verify(clientOrders, never()).place(any(), any(), any(), any());
    }
}
