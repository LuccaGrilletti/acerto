package br.com.acerto.order;

import br.com.acerto.account.AccountRule;
import br.com.acerto.account.AccountRuleException;
import br.com.acerto.account.PaymentMethod;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientService;
import br.com.acerto.menu.Dish;
import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.WeeklyMenu;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import br.com.acerto.auth.SecurityConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@WebMvcTest(OrderController.class)
@Import(SecurityConfig.class)
@WithMockUser(roles = "ADMIN")
class OrderControllerTest {

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 21, 9, 0);
    private static final LocalDate MONDAY = NOW.toLocalDate();
    private static final UUID JANE_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID NHOQUE_OFFERING = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID PANQUECA_OFFERING = UUID.fromString("00000000-0000-0000-0000-000000000011");

    @TestConfiguration
    static class FixedClock {
        @Bean
        Clock clock() {
            return Clock.fixed(ZonedDateTime.of(NOW, ZONE).toInstant(), ZONE);
        }
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private ClientService clientService;

    private MenuOffering nhoque;
    private MenuOffering panqueca;
    private Client jane;

    private static Dish dish(String name, String small, String large, Set<DishOption> options) {
        Dish dish = Dish.create(name, null, new BigDecimal(small), new BigDecimal(large), options);
        ReflectionTestUtils.setField(dish, "id", UUID.randomUUID());
        return dish;
    }

    @BeforeEach
    void setUp() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        nhoque = menu.addStockOffering(MONDAY, dish("Nhoque", "20", "25", Set.of(DishOption.WITHOUT_BEANS)), 0, 7);
        ReflectionTestUtils.setField(nhoque, "id", NHOQUE_OFFERING);
        panqueca = menu.addPreOrderOffering(MONDAY, dish("Panqueca", "18", "22", Set.of()), NOW.minusDays(1));
        ReflectionTestUtils.setField(panqueca, "id", PANQUECA_OFFERING);
        menu.publish();
        jane = Client.create("Jane Doe", "11999990000");
        ReflectionTestUtils.setField(jane, "id", JANE_ID);
    }

    private void stubForm() {
        when(orderService.availabilityOn(MONDAY)).thenReturn(List.of(
                new OfferingAvailability(nhoque, 0L, 7L),
                new OfferingAvailability(panqueca, null, null)));
        when(clientService.list()).thenReturn(List.of(jane));
    }

    private Order order(boolean paid) {
        List<OrderItem> items = List.of(
                OrderItem.of(nhoque, MealSize.LARGE, Set.of(DishOption.WITHOUT_BEANS), 2),
                OrderItem.of(panqueca, MealSize.SMALL, Set.of(), 1));
        return Order.place(JANE_ID, MONDAY, items, UUID.randomUUID(), paid ? UUID.randomUUID() : null,
                OrderActor.ADMIN, NOW);
    }

    @Test
    @DisplayName("Lists today's orders with client, items, total, payment and the production summary")
    void listsOrdersOfToday() throws Exception {
        when(orderService.listOn(MONDAY)).thenReturn(List.of(order(false)));
        when(clientService.list()).thenReturn(List.of(jane));

        mvc.perform(get("/admin/orders"))
                .andExpect(status().isOk())
                .andExpect(view().name("orders/list"))
                .andExpect(content().string(containsString("Pedidos de segunda-feira, 21/12/2026")))
                .andExpect(content().string(containsString("Jane Doe")))
                .andExpect(content().string(containsString("2x Nhoque G")))
                .andExpect(content().string(containsString("(Sem feijão)")))
                .andExpect(content().string(containsString("R$ 68,00")))
                .andExpect(content().string(containsString("Anotado na conta")))
                .andExpect(content().string(containsString("Produção do dia")))
                .andExpect(content().string(containsString("1x Panqueca P</strong>")))
                .andExpect(content().string(containsString("<li>Jane Doe (2x)</li>")))
                .andExpect(content().string(containsString("<li>Jane Doe</li>")))
                .andExpect(content().string(containsString("/admin/orders/new?date=2026-12-21")));
    }

    @Test
    @DisplayName("Every orders page has the admin menu, with the section marked, and a way to log out")
    void showsAdminNavigation() throws Exception {
        stubForm();

        for (String page : List.of("/admin/orders", "/admin/orders/new", "/admin/orders/unsettled")) {
            mvc.perform(get(page))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("href=\"/admin/orders\" aria-current=\"page\"")))
                    .andExpect(content().string(containsString("href=\"/admin/menus\"")))
                    .andExpect(content().string(containsString("href=\"/admin/accounts\"")))
                    .andExpect(content().string(containsString("href=\"/admin/clients\"")))
                    .andExpect(content().string(containsString("href=\"/admin/dishes\"")))
                    .andExpect(content().string(containsString("action=\"/logout\"")))
                    .andExpect(content().string(containsString("href=\"/password\"")));
        }
    }

    @Test
    @DisplayName("Opens the first item and the filled ones, leaving the empty ones folded")
    void opensFilledItems() throws Exception {
        Order order = savedOrder(false);
        when(orderService.get(order.getId())).thenReturn(order);
        stubForm();

        assertEquals(List.of("Item 1"), openItems(get("/admin/orders/new").param("date", "2026-12-21")));
        assertEquals(List.of("Item 1", "Item 2"),
                openItems(get("/admin/orders/new").param("from", order.getId().toString())));
    }

    @Test
    @DisplayName("Each dish carries the options it allows, so the form offers only those")
    void listsOptionsOfEachDish() throws Exception {
        stubForm();

        mvc.perform(get("/admin/orders/new").param("date", "2026-12-21"))
                .andExpect(content().string(containsString(
                        "data-options=\"WITHOUT_BEANS\" value=\"" + NHOQUE_OFFERING + ":LARGE\"")))
                .andExpect(content().string(not(containsString(
                        "data-options=\"WITHOUT_BEANS\" value=\"" + PANQUECA_OFFERING))));
    }

    private List<String> openItems(MockHttpServletRequestBuilder request) throws Exception {
        String page = mvc.perform(request).andReturn().getResponse().getContentAsString();
        return Pattern.compile("<details data-order-item open=\"open\">\\s*<summary>(Item \\d+)</summary>").matcher(page).results()
                .map(match -> match.group(1))
                .toList();
    }

    @Test
    @DisplayName("Shows another day and an empty-state message")
    void listsAnotherDay() throws Exception {
        when(orderService.listOn(MONDAY.plusDays(1))).thenReturn(List.of());

        mvc.perform(get("/admin/orders").param("date", "2026-12-22"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("terça-feira, 22/12/2026")))
                .andExpect(content().string(containsString("Nenhum pedido para este dia.")));
    }

    @Test
    @DisplayName("The form lists each offering and size with price and what is left, disabling sold-out sizes")
    void showsForm() throws Exception {
        stubForm();

        mvc.perform(get("/admin/orders/new").param("date", "2026-12-21"))
                .andExpect(status().isOk())
                .andExpect(view().name("orders/form"))
                .andExpect(content().string(containsString("Jane Doe")))
                .andExpect(content().string(containsString("Nhoque G — R$ 25,00 (restam 7)")))
                .andExpect(content().string(containsString("Panqueca P — R$ 18,00 (encomenda)")))
                .andExpect(content().string(containsString("disabled=\"disabled\">Nhoque P — R$ 20,00 (restam 0)")))
                .andExpect(content().string(containsString("Anotar na conta para pagar depois")));
    }

    @Test
    @DisplayName("Says so when the day has no published menu")
    void showsNoMenu() throws Exception {
        when(orderService.availabilityOn(MONDAY)).thenReturn(List.of());

        mvc.perform(get("/admin/orders/new"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nenhum cardápio publicado para este dia.")));
    }

    @Test
    @DisplayName("Places an order paid on the spot, ignoring empty rows")
    @SuppressWarnings("unchecked")
    void placesPaidOrder() throws Exception {
        when(orderService.placeByAdmin(any(), any(), any(), any())).thenReturn(order(true));

        mvc.perform(post("/admin/orders").with(csrf())
                        .param("date", "2026-12-21")
                        .param("clientId", JANE_ID.toString())
                        .param("items[0].choice", NHOQUE_OFFERING + ":LARGE")
                        .param("items[0].quantity", "2")
                        .param("items[0].options", "WITHOUT_BEANS")
                        .param("items[1].choice", "")
                        .param("items[1].quantity", "1")
                        .param("items[2].choice", PANQUECA_OFFERING + ":SMALL")
                        .param("items[2].quantity", "1")
                        .param("paymentMethod", "PIX"))
                .andExpect(redirectedUrl("/admin/orders?date=2026-12-21"))
                .andExpect(flash().attribute("message", "Pedido lançado e pago: R$ 68,00"));

        ArgumentCaptor<List<OrderLine>> lines = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Settlement> settlement = ArgumentCaptor.forClass(Settlement.class);
        verify(orderService).placeByAdmin(eq(JANE_ID), eq(MONDAY), lines.capture(), settlement.capture());
        assertEquals(List.of(
                new OrderLine(NHOQUE_OFFERING, MealSize.LARGE, Set.of(DishOption.WITHOUT_BEANS), 2),
                new OrderLine(PANQUECA_OFFERING, MealSize.SMALL, Set.of(), 1)), lines.getValue());
        assertEquals(Settlement.payNow(PaymentMethod.PIX), settlement.getValue());
    }

    @Test
    @DisplayName("Notes the order to pay later when the switch is on, without a payment method")
    void placesOrderToPayLater() throws Exception {
        when(orderService.placeByAdmin(any(), any(), any(), any())).thenReturn(order(false));

        mvc.perform(post("/admin/orders").with(csrf())
                        .param("date", "2026-12-21")
                        .param("clientId", JANE_ID.toString())
                        .param("items[0].choice", NHOQUE_OFFERING + ":LARGE")
                        .param("items[0].quantity", "1")
                        .param("payLater", "true"))
                .andExpect(flash().attribute("message", "Pedido anotado na conta: R$ 68,00"));

        ArgumentCaptor<Settlement> settlement = ArgumentCaptor.forClass(Settlement.class);
        verify(orderService).placeByAdmin(any(), any(), any(), settlement.capture());
        assertInstanceOf(Settlement.PayLater.class, settlement.getValue());
    }

    @Test
    @DisplayName("Requires a client, an item and a payment method unless paying later")
    void rejectsIncompleteForm() throws Exception {
        stubForm();

        mvc.perform(post("/admin/orders").with(csrf()).param("date", "2026-12-21"))
                .andExpect(status().isOk())
                .andExpect(view().name("orders/form"))
                .andExpect(model().attributeHasFieldErrors("form", "clientId", "anyItemFilled", "settlementChosen"))
                .andExpect(content().string(containsString("Adicione pelo menos um item")))
                .andExpect(content().string(containsString("Escolha a forma de pagamento ou marque para anotar")));

        verify(orderService, never()).placeByAdmin(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Rejects a tampered choice or a row without quantity")
    void rejectsInvalidRows() throws Exception {
        stubForm();

        mvc.perform(post("/admin/orders").with(csrf())
                        .param("date", "2026-12-21")
                        .param("clientId", JANE_ID.toString())
                        .param("items[0].choice", "not-an-offering")
                        .param("items[1].choice", NHOQUE_OFFERING + ":LARGE")
                        .param("items[1].quantity", "")
                        .param("paymentMethod", "CASH"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "itemsValid"));

        verify(orderService, never()).placeByAdmin(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Shows a broken order rule, keeping what was typed")
    void showsRuleViolation() throws Exception {
        stubForm();
        when(orderService.placeByAdmin(any(), any(), any(), any()))
                .thenThrow(new OrderRuleException(OrderRule.OUT_OF_STOCK, "Nhoque G (restam 2)"));

        mvc.perform(post("/admin/orders").with(csrf())
                        .param("date", "2026-12-21")
                        .param("clientId", JANE_ID.toString())
                        .param("items[0].choice", NHOQUE_OFFERING + ":LARGE")
                        .param("items[0].quantity", "3")
                        .param("paymentMethod", "CASH"))
                .andExpect(status().isOk())
                .andExpect(view().name("orders/form"))
                .andExpect(content().string(containsString("Não há marmitas suficientes: Nhoque G (restam 2)")))
                .andExpect(content().string(containsString(
                        "value=\"" + NHOQUE_OFFERING + ":LARGE\" selected=\"selected\"")));
    }

    @Test
    @DisplayName("Rejects a POST without a CSRF token")
    void rejectsPostWithoutCsrf() throws Exception {
        mvc.perform(post("/admin/orders").param("date", "2026-12-21"))
                .andExpect(status().isForbidden());

        verify(orderService, never()).placeByAdmin(any(), any(), any(), any());
    }

    @Test
    @WithAnonymousUser
    @DisplayName("Sends an anonymous visitor to the login page")
    void redirectsAnonymousToLogin() throws Exception {
        mvc.perform(get("/admin/orders").accept(MediaType.TEXT_HTML))
                .andExpect(redirectedUrl("/login"));

        verify(orderService, never()).listOn(any());
    }

    private Order savedOrder(boolean paid) {
        Order order = order(paid);
        ReflectionTestUtils.setField(order, "id", UUID.randomUUID());
        return order;
    }

    @Test
    @DisplayName("Shows pickups and customer cancellations, and links the queue when it has orders")
    void showsPickupsAndQueueLink() throws Exception {
        Order picked = savedOrder(true);
        Order cancelled = savedOrder(false);
        when(orderService.listOn(MONDAY)).thenReturn(List.of(picked, cancelled));
        when(orderService.pickupsOf(any())).thenReturn(Map.of(picked.getId(),
                OrderPickup.of(picked, OrderActor.CLIENT, NOW)));
        when(orderService.cancellationsOf(any())).thenReturn(Map.of(cancelled.getId(),
                OrderCancellation.of(cancelled, "Cancelado pelo cliente", UUID.randomUUID(), OrderActor.CLIENT, NOW)));
        when(orderService.unsettled()).thenReturn(List.of(savedOrder(false), savedOrder(false)));
        when(clientService.list()).thenReturn(List.of(jane));

        mvc.perform(get("/admin/orders"))
                .andExpect(content().string(containsString("Retirado (confirmado pelo cliente)")))
                .andExpect(content().string(containsString("Cancelado pelo cliente")))
                .andExpect(content().string(containsString("2 pedido(s) sem confirmação de retirada")))
                .andExpect(content().string(containsString("href=\"/admin/orders/unsettled\"")));
    }

    @Test
    @DisplayName("Lists the queue of unsettled orders with pickup and cancel actions")
    void showsUnsettledQueue() throws Exception {
        Order order = savedOrder(false);
        when(orderService.unsettled()).thenReturn(List.of(order));
        when(clientService.list()).thenReturn(List.of(jane));

        mvc.perform(get("/admin/orders/unsettled"))
                .andExpect(status().isOk())
                .andExpect(view().name("orders/unsettled"))
                .andExpect(content().string(containsString("Jane Doe")))
                .andExpect(content().string(containsString("/admin/orders/" + order.getId() + "/pickup")))
                .andExpect(content().string(containsString("name=\"from\" value=\"unsettled\"")));
    }

    @Test
    @DisplayName("Settles a queued order by confirming the pickup or cancelling, back to the queue")
    void settlesFromQueue() throws Exception {
        Order order = savedOrder(false);
        when(orderService.get(order.getId())).thenReturn(order);

        mvc.perform(post("/admin/orders/{id}/pickup", order.getId()).with(csrf()))
                .andExpect(redirectedUrl("/admin/orders/unsettled"))
                .andExpect(flash().attribute("message", "Retirada registrada"));
        verify(orderService).confirmPickup(order.getId());

        mvc.perform(post("/admin/orders/{id}/cancel", order.getId()).with(csrf())
                        .param("reason", "Não retirou").param("from", "unsettled"))
                .andExpect(redirectedUrl("/admin/orders/unsettled"));
        mvc.perform(post("/admin/orders/{id}/cancel", order.getId()).with(csrf())
                        .param("reason", "Não retirou").param("from", "https://evil.example"))
                .andExpect(redirectedUrl("/admin/orders?date=2026-12-21"));
    }

    @Test
    @DisplayName("Shows a cancelled order with its reason, without cancel action, and leaves it out of production")
    void showsCancelledOrder() throws Exception {
        Order active = savedOrder(true);
        Order cancelled = savedOrder(false);
        OrderCancellation cancellation = OrderCancellation.of(cancelled, "Cliente viajou", UUID.randomUUID(), NOW);
        when(orderService.listOn(MONDAY)).thenReturn(List.of(active, cancelled));
        when(orderService.cancellationsOf(any())).thenReturn(Map.of(cancelled.getId(), cancellation));
        when(clientService.list()).thenReturn(List.of(jane));

        mvc.perform(get("/admin/orders"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Cancelado</strong>: <span>Cliente viajou</span>")))
                .andExpect(content().string(containsString("/admin/orders/" + active.getId() + "/cancel")))
                .andExpect(content().string(not(
                        containsString("/admin/orders/" + cancelled.getId() + "/cancel"))))
                .andExpect(content().string(containsString("/admin/orders/new?from=" + cancelled.getId())))
                .andExpect(content().string(containsString("2x Nhoque G</strong>")));
    }

    @Test
    @DisplayName("Cancels an order paid on the spot and explains the payment stays as credit")
    void cancelsPaidOrder() throws Exception {
        Order order = savedOrder(true);
        when(orderService.get(order.getId())).thenReturn(order);
        when(orderService.cancel(order.getId(), "Cliente viajou"))
                .thenReturn(OrderCancellation.of(order, "Cliente viajou", UUID.randomUUID(), NOW));

        mvc.perform(post("/admin/orders/{id}/cancel", order.getId()).with(csrf()).param("reason", "Cliente viajou"))
                .andExpect(redirectedUrl("/admin/orders?date=2026-12-21"))
                .andExpect(flash().attribute("message",
                        "Pedido cancelado; o valor pago continua na conta do cliente (abate a dívida ou vira crédito)"));
    }

    @Test
    @DisplayName("Explains a refused cancellation")
    void explainsRefusedCancellation() throws Exception {
        Order order = savedOrder(false);
        when(orderService.get(order.getId())).thenReturn(order);
        when(orderService.cancel(any(), any())).thenThrow(new OrderRuleException(OrderRule.ALREADY_CANCELLED));

        mvc.perform(post("/admin/orders/{id}/cancel", order.getId()).with(csrf()).param("reason", "De novo"))
                .andExpect(redirectedUrl("/admin/orders?date=2026-12-21"))
                .andExpect(flash().attribute("error", "Este pedido já foi cancelado"));
    }

    @Test
    @DisplayName("Returns 404 when cancelling an unknown order")
    void returnsNotFoundForUnknownOrder() throws Exception {
        UUID unknown = UUID.randomUUID();
        when(orderService.get(unknown)).thenThrow(new OrderNotFoundException(unknown));

        mvc.perform(post("/admin/orders/{id}/cancel", unknown).with(csrf()).param("reason", "Erro"))
                .andExpect(status().isNotFound());

        verify(orderService, never()).cancel(any(), any());
    }

    @Test
    @DisplayName("Duplicating fills a new form with the order's client, day, items and pay-later choice")
    void duplicatesOrder() throws Exception {
        Order order = savedOrder(false);
        when(orderService.get(order.getId())).thenReturn(order);
        stubForm();

        mvc.perform(get("/admin/orders/new").param("from", order.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(view().name("orders/form"))
                .andExpect(model().attribute("form", allOf(
                        hasProperty("clientId", is(JANE_ID)),
                        hasProperty("date", is(MONDAY)),
                        hasProperty("payLater", is(true)))))
                .andExpect(content().string(containsString(
                        "value=\"" + NHOQUE_OFFERING + ":LARGE\" selected=\"selected\"")))
                .andExpect(content().string(containsString(
                        "value=\"" + PANQUECA_OFFERING + ":SMALL\" selected=\"selected\"")))
                .andExpect(content().string(containsString(
                        "value=\"WITHOUT_BEANS\" id=\"items0.options1\" name=\"items[0].options\" checked=\"checked\"")))
                .andExpect(content().string(not(containsString(
                        "name=\"items[1].options\" checked=\"checked\""))));
    }

    @Test
    @DisplayName("Shows the discounts of an order and a discount form for active orders")
    void showsOrderDiscounts() throws Exception {
        Order order = savedOrder(false);
        UUID entryId = UUID.randomUUID();
        when(orderService.listOn(MONDAY)).thenReturn(List.of(order));
        when(orderService.discountsOf(any())).thenReturn(Map.of(order.getId(), List.of(
                OrderDiscount.of(order, entryId, new BigDecimal("10.00"), "Ajudou na entrega", NOW))));
        when(clientService.list()).thenReturn(List.of(jane));

        mvc.perform(get("/admin/orders"))
                .andExpect(content().string(containsString("Desconto de R$ 10,00: Ajudou na entrega")))
                .andExpect(content().string(containsString("/admin/orders/" + order.getId() + "/discounts")));
    }

    @Test
    @DisplayName("Grants a discount on an order and returns to its day")
    void grantsOrderDiscount() throws Exception {
        Order order = savedOrder(false);
        when(orderService.get(order.getId())).thenReturn(order);

        mvc.perform(post("/admin/orders/{id}/discounts", order.getId()).with(csrf())
                        .param("amount", "10.00")
                        .param("reason", "Cortesia"))
                .andExpect(redirectedUrl("/admin/orders?date=2026-12-21"))
                .andExpect(flash().attribute("message", "Desconto registrado no pedido"));

        verify(orderService).grantDiscount(order.getId(), new BigDecimal("10.00"), "Cortesia");
    }

    @Test
    @DisplayName("Explains refused order discounts from the order and from the account rules")
    void explainsRefusedOrderDiscount() throws Exception {
        Order order = savedOrder(true);
        when(orderService.get(order.getId())).thenReturn(order);
        when(orderService.grantDiscount(any(), any(), any()))
                .thenThrow(new OrderRuleException(OrderRule.DISCOUNT_EXCEEDS_ORDER))
                .thenThrow(new AccountRuleException(
                        AccountRule.DISCOUNT_EXCEEDS_DEBT));

        mvc.perform(post("/admin/orders/{id}/discounts", order.getId()).with(csrf())
                        .param("amount", "100.00").param("reason", "Demais"))
                .andExpect(flash().attribute("error",
                        "O desconto não pode ser maior do que o valor do pedido ainda sem desconto"));
        mvc.perform(post("/admin/orders/{id}/discounts", order.getId()).with(csrf())
                        .param("amount", "10.00").param("reason", "Pago"))
                .andExpect(flash().attribute("error", "O desconto não pode ser maior do que o cliente deve"));
    }

    @Test
    @DisplayName("Asks for an amount when the order discount has none")
    void requiresOrderDiscountAmount() throws Exception {
        Order order = savedOrder(false);
        when(orderService.get(order.getId())).thenReturn(order);

        mvc.perform(post("/admin/orders/{id}/discounts", order.getId()).with(csrf()).param("reason", "Sem valor"))
                .andExpect(flash().attribute("error", "Informe um valor maior que zero, com até duas casas decimais"));

        verify(orderService, never()).grantDiscount(any(), any(), any());
    }
}
