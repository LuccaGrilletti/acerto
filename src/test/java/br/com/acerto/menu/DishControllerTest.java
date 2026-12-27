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
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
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

@WebMvcTest(DishController.class)
@Import(SecurityConfig.class)
@WithMockUser(roles = "ADMIN")
class DishControllerTest {

    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final BigDecimal SMALL = new BigDecimal("20.00");
    private static final BigDecimal LARGE = new BigDecimal("25.50");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DishService dishService;

    private static Dish dish(String name, Set<DishOption> options) {
        Dish dish = Dish.create(name, "Ao sugo", SMALL, LARGE, options);
        ReflectionTestUtils.setField(dish, "id", ID);
        return dish;
    }

    @Test
    @DisplayName("Lists dishes with formatted prices, modifiers and actions")
    void listsDishes() throws Exception {
        when(dishService.list()).thenReturn(List.of(dish("Nhoque", Set.of(DishOption.WITHOUT_BEANS))));

        mvc.perform(get("/admin/dishes"))
                .andExpect(status().isOk())
                .andExpect(view().name("dishes/list"))
                .andExpect(content().string(containsString("href=\"/admin/dishes\" aria-current=\"page\"")))
                .andExpect(content().string(containsString("Nhoque")))
                .andExpect(content().string(containsString("R$ 20,00")))
                .andExpect(content().string(containsString("R$ 25,50")))
                .andExpect(content().string(containsString("Sem feijão")))
                .andExpect(content().string(not(containsString("Só prato principal"))))
                .andExpect(content().string(containsString("/admin/dishes/" + ID + "/edit")))
                .andExpect(content().string(containsString("/admin/dishes/" + ID + "/deactivate")));
    }

    @Test
    @DisplayName("Shows an empty-state message when there are no dishes")
    void listsNoDishes() throws Exception {
        when(dishService.list()).thenReturn(List.of());

        mvc.perform(get("/admin/dishes"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nenhum prato cadastrado.")));
    }

    @Test
    @DisplayName("Shows an empty form with a checkbox for each modifier")
    void showsNewForm() throws Exception {
        mvc.perform(get("/admin/dishes/new"))
                .andExpect(status().isOk())
                .andExpect(view().name("dishes/form"))
                .andExpect(content().string(containsString("href=\"/admin/dishes\" aria-current=\"page\"")))
                .andExpect(model().attributeExists("form"))
                .andExpect(model().attributeDoesNotExist("dishId"))
                .andExpect(content().string(containsString("Novo prato")))
                .andExpect(content().string(containsString("value=\"WITHOUT_BEANS\"")))
                .andExpect(content().string(containsString("value=\"PROTEIN_ONLY\"")));
    }

    @Test
    @DisplayName("Registers a valid dish with the checked modifiers and redirects to the list")
    void createsDish() throws Exception {
        mvc.perform(post("/admin/dishes").with(csrf())
                        .param("name", "Nhoque")
                        .param("description", "Ao sugo")
                        .param("priceSmall", "20.00")
                        .param("priceLarge", "25.50")
                        .param("options", "WITHOUT_BEANS", "PROTEIN_ONLY"))
                .andExpect(redirectedUrl("/admin/dishes"))
                .andExpect(flash().attribute("message", "Prato cadastrado"));

        verify(dishService).register("Nhoque", "Ao sugo", SMALL, LARGE,
                Set.of(DishOption.WITHOUT_BEANS, DishOption.PROTEIN_ONLY), List.of());
    }

    @Test
    @DisplayName("Registers a dish with no modifiers when no checkbox is checked")
    void createsDishWithoutOptions() throws Exception {
        mvc.perform(post("/admin/dishes").with(csrf())
                        .param("name", "Nhoque")
                        .param("priceSmall", "20.00")
                        .param("priceLarge", "25.50")
                        .param("_options", "on"))
                .andExpect(redirectedUrl("/admin/dishes"));

        verify(dishService).register("Nhoque", null, SMALL, LARGE, Set.of(), List.of());
    }

    @Test
    @DisplayName("Rejects missing name and prices without calling the service")
    void rejectsMissingFields() throws Exception {
        mvc.perform(post("/admin/dishes").with(csrf())
                        .param("name", " ")
                        .param("priceSmall", "")
                        .param("priceLarge", ""))
                .andExpect(status().isOk())
                .andExpect(view().name("dishes/form"))
                .andExpect(content().string(containsString("href=\"/admin/dishes\" aria-current=\"page\"")))
                .andExpect(model().attributeHasFieldErrors("form", "name", "priceSmall", "priceLarge"));

        verify(dishService, never()).register(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Rejects a zero price and a price with fractions of a cent")
    void rejectsInvalidPrices() throws Exception {
        mvc.perform(post("/admin/dishes").with(csrf())
                        .param("name", "Nhoque")
                        .param("priceSmall", "0")
                        .param("priceLarge", "25.555"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrorCode("form", "priceSmall", "DecimalMin"))
                .andExpect(model().attributeHasFieldErrorCode("form", "priceLarge", "Digits"));

        verify(dishService, never()).register(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Rejects a G price lower than the P price with a message on the form")
    void rejectsLargeCheaperThanSmall() throws Exception {
        mvc.perform(post("/admin/dishes").with(csrf())
                        .param("name", "Nhoque")
                        .param("priceSmall", "30.00")
                        .param("priceLarge", "20.00"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "largeNotCheaperThanSmall"))
                .andExpect(content().string(containsString("O preço G não pode ser menor que o preço P")));

        verify(dishService, never()).register(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Shows a duplicate name as an error on the name field")
    void rejectsDuplicateNameOnCreate() throws Exception {
        when(dishService.register(anyString(), any(), any(), any(), any(), any()))
                .thenThrow(new DuplicateDishNameException("Nhoque"));

        mvc.perform(post("/admin/dishes").with(csrf())
                        .param("name", "Nhoque")
                        .param("priceSmall", "20.00")
                        .param("priceLarge", "25.50"))
                .andExpect(status().isOk())
                .andExpect(view().name("dishes/form"))
                .andExpect(content().string(containsString("href=\"/admin/dishes\" aria-current=\"page\"")))
                .andExpect(model().attributeHasFieldErrorCode("form", "name", "duplicate"))
                .andExpect(content().string(containsString("Já existe um prato com este nome")));
    }

    @Test
    @DisplayName("Shows the edit form prefilled, with the allowed modifiers checked")
    void showsEditForm() throws Exception {
        when(dishService.get(ID)).thenReturn(dish("Nhoque", Set.of(DishOption.PROTEIN_ONLY)));

        mvc.perform(get("/admin/dishes/{id}/edit", ID))
                .andExpect(status().isOk())
                .andExpect(view().name("dishes/form"))
                .andExpect(content().string(containsString("href=\"/admin/dishes\" aria-current=\"page\"")))
                .andExpect(model().attribute("dishId", ID))
                .andExpect(content().string(containsString("Editar prato")))
                .andExpect(content().string(containsString("value=\"Nhoque\"")))
                .andExpect(content().string(containsString("value=\"PROTEIN_ONLY\" id=\"options2\" name=\"options\" checked=\"checked\"")))
                .andExpect(content().string(not(containsString("value=\"WITHOUT_BEANS\" id=\"options1\" name=\"options\" checked=\"checked\""))))
                .andExpect(content().string(containsString("action=\"/admin/dishes/" + ID + "\"")));
    }

    @Test
    @DisplayName("Returns 404 when editing a dish that does not exist")
    void returnsNotFoundForUnknownDish() throws Exception {
        when(dishService.get(ID)).thenThrow(new DishNotFoundException(ID));

        mvc.perform(get("/admin/dishes/{id}/edit", ID))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Updates a dish and redirects to the list")
    void updatesDish() throws Exception {
        mvc.perform(post("/admin/dishes/{id}", ID).with(csrf())
                        .param("name", "Nhoque de batata")
                        .param("description", "Ao sugo")
                        .param("priceSmall", "20.00")
                        .param("priceLarge", "25.50")
                        .param("options", "PROTEIN_ONLY"))
                .andExpect(redirectedUrl("/admin/dishes"))
                .andExpect(flash().attribute("message", "Prato atualizado"));

        verify(dishService).update(ID, "Nhoque de batata", "Ao sugo", SMALL, LARGE,
                Set.of(DishOption.PROTEIN_ONLY), List.of());
    }

    @Test
    @DisplayName("Keeps the edit mode when the update has a duplicate name")
    void rejectsDuplicateNameOnUpdate() throws Exception {
        when(dishService.update(any(), anyString(), any(), any(), any(), any(), any()))
                .thenThrow(new DuplicateDishNameException("Nhoque"));

        mvc.perform(post("/admin/dishes/{id}", ID).with(csrf())
                        .param("name", "Nhoque")
                        .param("priceSmall", "20.00")
                        .param("priceLarge", "25.50"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("dishId", ID))
                .andExpect(model().attributeHasFieldErrorCode("form", "name", "duplicate"))
                .andExpect(content().string(containsString("Editar prato")));
    }

    @Test
    @DisplayName("Returns 404 when updating a dish that does not exist")
    void returnsNotFoundWhenUpdatingUnknownDish() throws Exception {
        doThrow(new DishNotFoundException(ID)).when(dishService).update(any(), anyString(), any(), any(), any(), any(), any());

        mvc.perform(post("/admin/dishes/{id}", ID).with(csrf())
                        .param("name", "Nhoque")
                        .param("priceSmall", "20.00")
                        .param("priceLarge", "25.50"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Deactivates a dish and redirects to the list")
    void deactivatesDish() throws Exception {
        mvc.perform(post("/admin/dishes/{id}/deactivate", ID).with(csrf()))
                .andExpect(redirectedUrl("/admin/dishes"))
                .andExpect(flash().attribute("message", "Prato desativado"));

        verify(dishService).deactivate(ID);
    }

    @Test
    @DisplayName("Activates a dish and redirects to the list")
    void activatesDish() throws Exception {
        mvc.perform(post("/admin/dishes/{id}/activate", ID).with(csrf()))
                .andExpect(redirectedUrl("/admin/dishes"))
                .andExpect(flash().attribute("message", "Prato reativado"));

        verify(dishService).activate(ID);
    }

    @Test
    @DisplayName("Rejects a POST without a CSRF token")
    void rejectsPostWithoutCsrf() throws Exception {
        mvc.perform(post("/admin/dishes/{id}/deactivate", ID))
                .andExpect(status().isForbidden());

        verify(dishService, never()).deactivate(any());
    }

    @Test
    @WithAnonymousUser
    @DisplayName("Sends an anonymous visitor to the login page")
    void redirectsAnonymousToLogin() throws Exception {
        mvc.perform(get("/admin/dishes").accept(MediaType.TEXT_HTML))
                .andExpect(redirectedUrl("/login"));

        verify(dishService, never()).list();
    }

    private org.springframework.test.web.servlet.ResultActions postWithAccompaniments(String... params) throws Exception {
        var request = post("/admin/dishes").with(csrf()).param("name", "Strogonoff")
                .param("priceSmall", "20").param("priceLarge", "25").param("hasAccompaniments", "true");
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request);
    }

    @Test
    @DisplayName("Registers accompaniments, with or without a price, skipping blank rows")
    void registersAccompaniments() throws Exception {
        postWithAccompaniments("accompaniments[0].name", "Batata palha", "accompaniments[0].price", "",
                "accompaniments[1].name", "", "accompaniments[2].name", "Queijo", "accompaniments[2].price", "3.00")
                .andExpect(redirectedUrl("/admin/dishes"));

        verify(dishService).register("Strogonoff", null, new BigDecimal("20"), new BigDecimal("25"), Set.of(),
                List.of(new Accompaniment("Batata palha", null), new Accompaniment("Queijo", new BigDecimal("3"))));
    }

    @Test
    @DisplayName("Explains missing, repeated and comma-separated accompaniment names")
    void rejectsInvalidAccompaniments() throws Exception {
        postWithAccompaniments("accompaniments[0].name", "")
                .andExpect(content().string(containsString("Informe o nome do acompanhamento")));
        postWithAccompaniments("accompaniments[0].name", "Queijo", "accompaniments[1].name", "queijo ")
                .andExpect(content().string(containsString("Há acompanhamentos repetidos")));
        postWithAccompaniments("accompaniments[0].name", "Queijo, salada")
                .andExpect(content().string(containsString("sem vírgula")))
                .andExpect(content().string(containsString("name=\"accompaniments[0].name\" value=\"Queijo, salada\"")))
                .andExpect(content().string(containsString("name=\"accompaniments[{index}].name\"")));

        verify(dishService, never()).register(any(), any(), any(), any(), any(), any());
    }
}
