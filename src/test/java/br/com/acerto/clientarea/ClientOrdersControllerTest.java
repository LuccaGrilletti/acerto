package br.com.acerto.clientarea;

import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.auth.Role;
import br.com.acerto.auth.SecurityConfig;
import br.com.acerto.menu.Dish;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.WeeklyMenu;
import br.com.acerto.order.ClientOrderView;
import br.com.acerto.order.ClientOrders;
import br.com.acerto.order.OrderItem;
import br.com.acerto.order.OrderNotFoundException;
import br.com.acerto.order.OrderRule;
import br.com.acerto.order.OrderRuleException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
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

@WebMvcTest(ClientOrdersController.class)
@Import(SecurityConfig.class)
class ClientOrdersControllerTest {

    private static final UUID JANE_ID = UUID.randomUUID();
    private static final AuthenticatedUser JANE = new AuthenticatedUser(UUID.randomUUID(), JANE_ID,
            "jane@example.com", Role.CLIENT, true, null);
    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ClientOrders clientOrders;

    private static ClientOrderView view(ClientOrderView.Status status, boolean canConfirm, boolean canCancel) {
        return new ClientOrderView(ORDER_ID, MONDAY, List.of(), new BigDecimal("50.00"), new BigDecimal("10.00"),
                status, MONDAY.atTime(23, 30), canConfirm, canCancel);
    }

    @Test
    @DisplayName("Lists the customer's own orders with the price after discount and the allowed actions")
    void listsOwnOrders() throws Exception {
        when(clientOrders.list(JANE_ID)).thenReturn(List.of(view(ClientOrderView.Status.OPEN, true, true)));

        mvc.perform(get("/client/orders").with(user(JANE)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("R$ 40,00")))
                .andExpect(content().string(containsString("(desconto de R$ 10,00)")))
                .andExpect(content().string(containsString("Aguardando retirada")))
                .andExpect(content().string(containsString("/client/orders/" + ORDER_ID + "/pickup")))
                .andExpect(content().string(containsString("/client/orders/" + ORDER_ID + "/cancel")))
                .andExpect(content().string(containsString("até 21/12 23:30")));
    }

    @Test
    @DisplayName("Shows the outcome of the last action, announced to screen readers")
    void showsFlashMessages() throws Exception {
        when(clientOrders.list(JANE_ID)).thenReturn(List.of());

        mvc.perform(get("/client/orders").with(user(JANE)).flashAttr("message", "Retirada confirmada."))
                .andExpect(content().string(containsString("<p role=\"status\">Retirada confirmada.</p>")));
        mvc.perform(get("/client/orders").with(user(JANE)).flashAttr("error", "O prazo acabou."))
                .andExpect(content().string(containsString("<p role=\"alert\">O prazo acabou.</p>")));
    }

    @Test
    @DisplayName("Shows the full price struck through next to a promotional price")
    void showsPromotionalPrice() throws Exception {
        Dish nhoque = Dish.create("Nhoque", null, new BigDecimal("20"), new BigDecimal("25"), Set.of());
        ReflectionTestUtils.setField(nhoque, "id", UUID.randomUUID());
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        MenuOffering offering = menu.addStockOffering(MONDAY, nhoque, 5, 5);
        UUID offeringId = UUID.randomUUID();
        ReflectionTestUtils.setField(offering, "id", offeringId);
        menu.publish();
        menu.setPromotionalPrices(offeringId, null, new BigDecimal("15"));
        OrderItem promo = OrderItem.of(offering, MealSize.LARGE, Set.of(), 2);
        when(clientOrders.list(JANE_ID)).thenReturn(List.of(new ClientOrderView(ORDER_ID, MONDAY, List.of(promo),
                new BigDecimal("30.00"), BigDecimal.ZERO, ClientOrderView.Status.OPEN, MONDAY.atTime(23, 30),
                false, true)));

        mvc.perform(get("/client/orders").with(user(JANE)))
                .andExpect(content().string(containsString("2x Nhoque G")))
                .andExpect(content().string(containsString("<del>R$ 25,00</del>")))
                .andExpect(content().string(containsString("R$ 15,00")))
                .andExpect(content().string(not(containsString("(desconto"))));
    }

    @Test
    @DisplayName("Offers no action on an order picked up or past its deadline")
    void hidesActions() throws Exception {
        when(clientOrders.list(JANE_ID)).thenReturn(List.of(view(ClientOrderView.Status.PICKED_UP, false, false)));

        mvc.perform(get("/client/orders").with(user(JANE)))
                .andExpect(content().string(containsString("Retirado")))
                .andExpect(content().string(not(containsString("/pickup"))))
                .andExpect(content().string(not(containsString("/cancel"))));
    }

    @Test
    @DisplayName("Confirms a pickup and cancels with the client id from the session")
    void actsWithSessionClient() throws Exception {
        mvc.perform(post("/client/orders/{id}/pickup", ORDER_ID).with(user(JANE)).with(csrf()))
                .andExpect(redirectedUrl("/client/orders"))
                .andExpect(flash().attributeExists("message"));
        verify(clientOrders).confirmPickup(JANE_ID, ORDER_ID);

        mvc.perform(post("/client/orders/{id}/cancel", ORDER_ID).with(user(JANE)).with(csrf()))
                .andExpect(redirectedUrl("/client/orders"))
                .andExpect(flash().attribute("message", "Pedido cancelado. Se você já tinha pago, o valor fica na sua conta: abate o que você deve ou vira crédito."));
        verify(clientOrders).cancel(JANE_ID, ORDER_ID);
    }

    @Test
    @DisplayName("Explains a refused action, and answers 404 for an order that is not the customer's")
    void refusals() throws Exception {
        doThrow(new OrderRuleException(OrderRule.CUSTOMER_DEADLINE_PASSED)).when(clientOrders).cancel(JANE_ID, ORDER_ID);
        mvc.perform(post("/client/orders/{id}/cancel", ORDER_ID).with(user(JANE)).with(csrf()))
                .andExpect(flash().attribute("error", OrderRule.CUSTOMER_DEADLINE_PASSED.getMessage()));

        doThrow(new OrderNotFoundException(ORDER_ID)).when(clientOrders).confirmPickup(JANE_ID, ORDER_ID);
        mvc.perform(post("/client/orders/{id}/pickup", ORDER_ID).with(user(JANE)).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("An admin is not a customer")
    void adminForbidden() throws Exception {
        mvc.perform(post("/client/orders/{id}/cancel", ORDER_ID).with(csrf())).andExpect(status().isForbidden());
        verify(clientOrders, never()).cancel(any(), any());
    }

    @Test
    @DisplayName("Needs the CSRF token")
    void requiresCsrf() throws Exception {
        mvc.perform(post("/client/orders/{id}/cancel", ORDER_ID).with(user(JANE))).andExpect(status().isForbidden());
        verify(clientOrders, never()).cancel(any(), any());
    }
}
