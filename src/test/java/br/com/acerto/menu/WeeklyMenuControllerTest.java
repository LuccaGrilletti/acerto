package br.com.acerto.menu;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import br.com.acerto.auth.SecurityConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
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

@WebMvcTest(WeeklyMenuController.class)
@Import(SecurityConfig.class)
@WithMockUser(roles = "ADMIN")
class WeeklyMenuControllerTest {

    private static final UUID MENU_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID DISH_ID = UUID.fromString("00000000-0000-0000-0000-000000000020");
    private static final UUID OFFERING_ID = UUID.fromString("00000000-0000-0000-0000-000000000030");
    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final LocalDate WEDNESDAY = MONDAY.plusDays(2);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private WeeklyMenuService menuService;

    @MockitoBean
    private DishService dishService;

    private static Dish dish(String name) {
        Dish dish = Dish.create(name, null, new BigDecimal("20"), new BigDecimal("25"), Set.of());
        ReflectionTestUtils.setField(dish, "id", DISH_ID);
        return dish;
    }

    private static WeeklyMenu emptyMenu() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        ReflectionTestUtils.setField(menu, "id", MENU_ID);
        return menu;
    }

    private static WeeklyMenu menuWithOfferings() {
        WeeklyMenu menu = emptyMenu();
        MenuOffering stock = menu.addStockOffering(MONDAY, dish("Panqueca"), 10, 5);
        ReflectionTestUtils.setField(stock, "id", OFFERING_ID);
        MenuOffering preOrder = menu.addPreOrderOffering(WEDNESDAY, dish("Nhoque"),
                LocalDateTime.of(2026, 12, 22, 23, 59));
        ReflectionTestUtils.setField(preOrder, "id", UUID.randomUUID());
        return menu;
    }

    @Test
    @DisplayName("Lists menus with their week and status, and the creation form")
    void listsMenus() throws Exception {
        when(menuService.list()).thenReturn(List.of(emptyMenu()));

        mvc.perform(get("/admin/menus"))
                .andExpect(status().isOk())
                .andExpect(view().name("menus/list"))
                .andExpect(content().string(containsString("href=\"/admin/menus\" aria-current=\"page\"")))
                .andExpect(model().attributeExists("newMenuForm"))
                .andExpect(content().string(containsString("21/12 a 27/12/2026")))
                .andExpect(content().string(containsString("Rascunho")))
                .andExpect(content().string(containsString("/admin/menus/" + MENU_ID)));
    }

    @Test
    @DisplayName("Shows an empty-state message when there are no menus")
    void listsNoMenus() throws Exception {
        when(menuService.list()).thenReturn(List.of());

        mvc.perform(get("/admin/menus"))
                .andExpect(content().string(containsString("Nenhum cardápio criado.")));
    }

    @Test
    @DisplayName("Creates the menu of the chosen day's week and opens it")
    void createsMenu() throws Exception {
        when(menuService.createForWeekOf(WEDNESDAY)).thenReturn(emptyMenu());

        mvc.perform(post("/admin/menus").with(csrf()).param("day", "2026-12-23"))
                .andExpect(redirectedUrl("/admin/menus/" + MENU_ID))
                .andExpect(flash().attribute("message", "Cardápio criado"));
    }

    @Test
    @DisplayName("Requires a day to create a menu")
    void rejectsMissingDay() throws Exception {
        mvc.perform(post("/admin/menus").with(csrf()).param("day", ""))
                .andExpect(status().isOk())
                .andExpect(view().name("menus/list"))
                .andExpect(model().attributeHasFieldErrors("newMenuForm", "day"));

        verify(menuService, never()).createForWeekOf(any());
    }

    @Test
    @DisplayName("Shows a duplicate week as an error on the day field")
    void rejectsDuplicateWeek() throws Exception {
        when(menuService.createForWeekOf(any())).thenThrow(new DuplicateWeeklyMenuException(MONDAY));

        mvc.perform(post("/admin/menus").with(csrf()).param("day", "2026-12-23"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrorCode("newMenuForm", "day", "duplicate"))
                .andExpect(content().string(containsString("Já existe um cardápio para esta semana")));
    }

    @Test
    @DisplayName("Shows each day in Portuguese with its offerings, sale details and draft actions")
    void showsDraftMenu() throws Exception {
        when(menuService.get(MENU_ID)).thenReturn(menuWithOfferings());
        when(dishService.listActive()).thenReturn(List.of(dish("Nhoque")));

        mvc.perform(get("/admin/menus/{id}", MENU_ID))
                .andExpect(status().isOk())
                .andExpect(view().name("menus/detail"))
                .andExpect(content().string(containsString("href=\"/admin/menus\" aria-current=\"page\"")))
                .andExpect(content().string(containsString("segunda-feira, 21/12")))
                .andExpect(content().string(containsString("quarta-feira, 23/12")))
                .andExpect(content().string(containsString("Panqueca")))
                .andExpect(content().string(containsString("(P: 10, G: 5)")))
                .andExpect(content().string(containsString("(encomendas até 22/12 23:59)")))
                .andExpect(content().string(containsString("Nenhum prato neste dia.")))
                .andExpect(content().string(containsString(
                        "/admin/menus/" + MENU_ID + "/offerings/" + OFFERING_ID + "/remove")))
                .andExpect(content().string(containsString("data-date=\"2026-12-23\" data-label=\"quarta-feira, 23/12\"")))
                .andExpect(content().string(not(containsString("data-open="))))
                .andExpect(content().string(not(containsString("Já pedidas"))))
                .andExpect(content().string(containsString("Publicar cardápio")));
    }

    @Test
    @DisplayName("A published menu offers what each dish still allows: remove without orders, close with them")
    void showsPublishedMenu() throws Exception {
        WeeklyMenu menu = menuWithOfferings();
        menu.publish();
        UUID preOrder = menu.offeringsOn(WEDNESDAY).getFirst().getId();
        when(menuService.get(MENU_ID)).thenReturn(menu);
        when(menuService.orderedMeals(menu)).thenReturn(Map.of(OFFERING_ID, new OrderedMeals(3, 2)));

        mvc.perform(get("/admin/menus/{id}", MENU_ID))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Publicado")))
                .andExpect(content().string(containsString("Adicionar prato")))
                .andExpect(content().string(containsString("Já pedidas: P 3, G 2")))
                .andExpect(content().string(containsString("min=\"3\"")))
                .andExpect(content().string(containsString(OFFERING_ID + "/close")))
                .andExpect(content().string(not(containsString(OFFERING_ID + "/remove"))))
                .andExpect(content().string(containsString(preOrder + "/remove")))
                .andExpect(content().string(not(containsString(preOrder + "/close"))))
                .andExpect(content().string(not(containsString(preOrder + "/stock"))))
                .andExpect(content().string(not(containsString("Publicar cardápio"))));
    }

    @Test
    @DisplayName("Labels an offering with closed sales and offers to reopen it")
    void showsClosedSales() throws Exception {
        WeeklyMenu menu = menuWithOfferings();
        menu.publish();
        menu.closeSales(OFFERING_ID);
        when(menuService.get(MENU_ID)).thenReturn(menu);
        when(menuService.orderedMeals(menu)).thenReturn(Map.of(OFFERING_ID, OrderedMeals.NONE));

        mvc.perform(get("/admin/menus/{id}", MENU_ID))
                .andExpect(content().string(containsString("Vendas encerradas")))
                .andExpect(content().string(containsString(OFFERING_ID + "/reopen")))
                .andExpect(content().string(not(containsString(OFFERING_ID + "/close"))));
    }

    @Test
    @DisplayName("Changes quantities, closes and reopens sales, returning to the dish")
    void editsOffering() throws Exception {
        String offering = "/admin/menus/" + MENU_ID + "/offerings/" + OFFERING_ID;
        String back = "/admin/menus/" + MENU_ID + "#prato-" + OFFERING_ID;

        mvc.perform(post(offering + "/stock").with(csrf()).param("small", "4").param("large", "0"))
                .andExpect(redirectedUrl(back))
                .andExpect(flash().attribute("message", "Quantidade atualizada"));
        mvc.perform(post(offering + "/close").with(csrf())).andExpect(redirectedUrl(back));
        mvc.perform(post(offering + "/reopen").with(csrf())).andExpect(redirectedUrl(back));

        verify(menuService).changeStock(MENU_ID, OFFERING_ID, 4, 0);
        verify(menuService).closeSales(MENU_ID, OFFERING_ID);
        verify(menuService).reopenSales(MENU_ID, OFFERING_ID);
    }

    @Test
    @DisplayName("Explains a refused quantity, whether missing or below what was ordered")
    void explainsRefusedQuantity() throws Exception {
        String stock = "/admin/menus/" + MENU_ID + "/offerings/" + OFFERING_ID + "/stock";
        doThrow(new MenuRuleException(MenuRule.QUANTITY_BELOW_ORDERED))
                .when(menuService).changeStock(MENU_ID, OFFERING_ID, 1, 0);

        mvc.perform(post(stock).with(csrf()).param("small", "1").param("large", "0"))
                .andExpect(redirectedUrl("/admin/menus/" + MENU_ID))
                .andExpect(flash().attribute("error", MenuRule.QUANTITY_BELOW_ORDERED.getMessage()));
        mvc.perform(post(stock).with(csrf()).param("small", "").param("large", "2"))
                .andExpect(redirectedUrl("/admin/menus/" + MENU_ID))
                .andExpect(flash().attribute("error", MenuRule.INVALID_STOCK_QUANTITIES.getMessage()));
    }

    @Test
    @DisplayName("Returns 404 for an unknown menu")
    void returnsNotFoundForUnknownMenu() throws Exception {
        when(menuService.get(MENU_ID)).thenThrow(new WeeklyMenuNotFoundException(MENU_ID));

        mvc.perform(get("/admin/menus/{id}", MENU_ID))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Adds a stock offering and returns to the menu")
    void addsStockOffering() throws Exception {
        mvc.perform(post("/admin/menus/{id}/offerings", MENU_ID).with(csrf())
                        .param("date", "2026-12-23")
                        .param("dishId", DISH_ID.toString())
                        .param("saleMode", "STOCK")
                        .param("smallQuantity", "10")
                        .param("largeQuantity", "0"))
                .andExpect(redirectedUrl("/admin/menus/" + MENU_ID + "#dia-2026-12-23"))
                .andExpect(flash().attribute("message", "Prato adicionado ao cardápio"));

        verify(menuService).addStockOffering(MENU_ID, WEDNESDAY, DISH_ID, 10, 0);
    }

    @Test
    @DisplayName("Adds a pre-order offering, ignoring any quantity typed")
    void addsPreOrderOffering() throws Exception {
        mvc.perform(post("/admin/menus/{id}/offerings", MENU_ID).with(csrf())
                        .param("date", "2026-12-23")
                        .param("dishId", DISH_ID.toString())
                        .param("saleMode", "PRE_ORDER")
                        .param("smallQuantity", ""))
                .andExpect(redirectedUrl("/admin/menus/" + MENU_ID + "#dia-2026-12-23"));

        verify(menuService).addPreOrderOffering(MENU_ID, WEDNESDAY, DISH_ID);
        verify(menuService, never()).addStockOffering(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("Rejects a stock offering without quantities, keeping the menu on screen")
    void rejectsStockWithoutQuantities() throws Exception {
        when(menuService.get(MENU_ID)).thenReturn(emptyMenu());

        mvc.perform(post("/admin/menus/{id}/offerings", MENU_ID).with(csrf())
                        .param("date", "2026-12-23")
                        .param("dishId", DISH_ID.toString())
                        .param("saleMode", "STOCK")
                        .param("smallQuantity", "0")
                        .param("largeQuantity", "0"))
                .andExpect(status().isOk())
                .andExpect(view().name("menus/detail"))
                .andExpect(model().attributeHasFieldErrors("offeringForm", "stockQuantitiesValid"))
                .andExpect(content().string(containsString("com pelo menos uma marmita")));

        verify(menuService, never()).addStockOffering(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("Requires day and dish")
    void rejectsMissingDayAndDish() throws Exception {
        when(menuService.get(MENU_ID)).thenReturn(emptyMenu());

        mvc.perform(post("/admin/menus/{id}/offerings", MENU_ID).with(csrf())
                        .param("date", "")
                        .param("dishId", "")
                        .param("saleMode", "PRE_ORDER"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("offeringForm", "date", "dishId"));

        verify(menuService, never()).addPreOrderOffering(any(), any(), any());
    }

    @Test
    @DisplayName("Shows a broken menu rule as a message on the form")
    void showsRuleViolation() throws Exception {
        when(menuService.get(MENU_ID)).thenReturn(emptyMenu());
        when(menuService.addPreOrderOffering(any(), any(), any()))
                .thenThrow(new MenuRuleException(MenuRule.DISH_ALREADY_ON_DAY));

        mvc.perform(post("/admin/menus/{id}/offerings", MENU_ID).with(csrf())
                        .param("date", "2026-12-23")
                        .param("dishId", DISH_ID.toString())
                        .param("saleMode", "PRE_ORDER"))
                .andExpect(status().isOk())
                .andExpect(view().name("menus/detail"))
                .andExpect(model().attributeHasErrors("offeringForm"))
                .andExpect(content().string(containsString("data-open=\"true\"")))
                .andExpect(content().string(containsString("Este prato já está no cardápio deste dia")));
    }

    @Test
    @DisplayName("Removes an offering and returns to the menu")
    void removesOffering() throws Exception {
        mvc.perform(post("/admin/menus/{id}/offerings/{offeringId}/remove", MENU_ID, OFFERING_ID).with(csrf()))
                .andExpect(redirectedUrl("/admin/menus/" + MENU_ID))
                .andExpect(flash().attribute("message", "Prato removido do cardápio"));

        verify(menuService).removeOffering(MENU_ID, OFFERING_ID);
    }

    @Test
    @DisplayName("Publishes a menu and returns to it")
    void publishesMenu() throws Exception {
        mvc.perform(post("/admin/menus/{id}/publish", MENU_ID).with(csrf()))
                .andExpect(redirectedUrl("/admin/menus/" + MENU_ID))
                .andExpect(flash().attribute("message", "Cardápio publicado"));

        verify(menuService).publish(MENU_ID);
    }

    @Test
    @DisplayName("Explains why an empty menu cannot be published")
    void refusesToPublishEmptyMenu() throws Exception {
        doThrow(new MenuRuleException(MenuRule.EMPTY_MENU)).when(menuService).publish(MENU_ID);

        mvc.perform(post("/admin/menus/{id}/publish", MENU_ID).with(csrf()))
                .andExpect(redirectedUrl("/admin/menus/" + MENU_ID))
                .andExpect(flash().attribute("error", "Adicione pelo menos um prato antes de publicar"));
    }

    @Test
    @DisplayName("Rejects a POST without a CSRF token")
    void rejectsPostWithoutCsrf() throws Exception {
        mvc.perform(post("/admin/menus/{id}/publish", MENU_ID))
                .andExpect(status().isForbidden());

        verify(menuService, never()).publish(any());
    }

    @Test
    @WithAnonymousUser
    @DisplayName("Sends an anonymous visitor to the login page")
    void redirectsAnonymousToLogin() throws Exception {
        mvc.perform(get("/admin/menus").accept(MediaType.TEXT_HTML))
                .andExpect(redirectedUrl("/login"));

        verify(menuService, never()).list();
    }

    @Test
    @DisplayName("Shows promotional prices and a promotion form, also on a published menu")
    void showsPromotion() throws Exception {
        WeeklyMenu menu = menuWithOfferings();
        menu.setPromotionalPrices(OFFERING_ID, null, new BigDecimal("15"));
        menu.publish();
        when(menuService.get(MENU_ID)).thenReturn(menu);

        mvc.perform(get("/admin/menus/{id}", MENU_ID))
                .andExpect(content().string(containsString("G R$ 15,00")))
                .andExpect(content().string(containsString(
                        "/admin/menus/" + MENU_ID + "/offerings/" + OFFERING_ID + "/promotion")));
    }

    @Test
    @DisplayName("Saves and clears promotional prices")
    void setsAndClearsPromotion() throws Exception {
        mvc.perform(post("/admin/menus/{id}/offerings/{offeringId}/promotion", MENU_ID, OFFERING_ID).with(csrf())
                        .param("small", "")
                        .param("large", "15.00"))
                .andExpect(redirectedUrl("/admin/menus/" + MENU_ID))
                .andExpect(flash().attribute("message", "Preço promocional salvo"));
        mvc.perform(post("/admin/menus/{id}/offerings/{offeringId}/promotion", MENU_ID, OFFERING_ID).with(csrf()))
                .andExpect(flash().attribute("message", "Promoção removida"));

        verify(menuService).setPromotionalPrices(MENU_ID, OFFERING_ID, null, new BigDecimal("15.00"));
        verify(menuService).setPromotionalPrices(MENU_ID, OFFERING_ID, null, null);
    }

    @Test
    @DisplayName("Explains an invalid promotional price")
    void rejectsInvalidPromotion() throws Exception {
        doThrow(new IllegalArgumentException("bad")).when(menuService)
                .setPromotionalPrices(any(), any(), any(), any());

        mvc.perform(post("/admin/menus/{id}/offerings/{offeringId}/promotion", MENU_ID, OFFERING_ID).with(csrf())
                        .param("small", "0"))
                .andExpect(flash().attribute("error",
                        "Preço promocional inválido: use valores maiores que zero, com até duas casas decimais"));
    }

    @Test
    @DisplayName("Labels clearance offerings and links to building a clearance from the week")
    void showsClearance() throws Exception {
        WeeklyMenu menu = menuWithOfferings();
        menu.publish();
        menu.addClearanceOffering(MONDAY.plusDays(5), dish("Picadinho"), 2, 3, new BigDecimal("12"), new BigDecimal("15"));
        when(menuService.get(MENU_ID)).thenReturn(menu);

        mvc.perform(get("/admin/menus/{id}", MENU_ID))
                .andExpect(content().string(containsString("Saldão")))
                .andExpect(content().string(containsString("/admin/menus/" + MENU_ID + "/clearance")));
    }
}
