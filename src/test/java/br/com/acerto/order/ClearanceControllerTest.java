package br.com.acerto.order;

import br.com.acerto.menu.Dish;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.MenuRule;
import br.com.acerto.menu.MenuRuleException;
import br.com.acerto.menu.WeeklyMenu;
import br.com.acerto.menu.WeeklyMenuService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import br.com.acerto.auth.SecurityConfig;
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

@WebMvcTest(ClearanceController.class)
@Import(SecurityConfig.class)
@WithMockUser(roles = "ADMIN")
class ClearanceControllerTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final UUID MENU_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID OFFERING_ID = UUID.fromString("00000000-0000-0000-0000-000000000020");
    private static final UUID TARGET_ID = UUID.fromString("00000000-0000-0000-0000-000000000030");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ClearanceService clearanceService;

    @MockitoBean
    private WeeklyMenuService menuService;

    @BeforeEach
    void setUp() {
        WeeklyMenu menu = WeeklyMenu.startingOn(MONDAY);
        ReflectionTestUtils.setField(menu, "id", MENU_ID);
        Dish nhoque = Dish.create("Nhoque", null, new BigDecimal("20"), new BigDecimal("25"), Set.of());
        ReflectionTestUtils.setField(nhoque, "id", UUID.randomUUID());
        MenuOffering offering = menu.addStockOffering(MONDAY, nhoque, 5, 10);
        ReflectionTestUtils.setField(offering, "id", OFFERING_ID);
        when(menuService.get(MENU_ID)).thenReturn(menu);
        when(clearanceService.leftoversOf(MENU_ID)).thenReturn(List.of(new ClearanceService.Leftover(offering, 5, 7)));
    }

    @Test
    @DisplayName("Shows each stock offering with its leftovers prefilled and editable")
    void showsLeftovers() throws Exception {
        mvc.perform(get("/admin/menus/{id}/clearance", MENU_ID))
                .andExpect(status().isOk())
                .andExpect(view().name("menus/clearance"))
                .andExpect(content().string(containsString("href=\"/admin/menus\" aria-current=\"page\"")))
                .andExpect(content().string(containsString("aria-label=\"Sobra P de Nhoque\"")))
                .andExpect(content().string(containsString("segunda-feira, 21/12")))
                .andExpect(content().string(containsString("Nhoque")))
                .andExpect(content().string(containsString("name=\"rows[0].small\" value=\"5\"")))
                .andExpect(content().string(containsString("name=\"rows[0].large\" value=\"7\"")));
    }

    @Test
    @DisplayName("Creates the clearance with the corrected counts and opens the target menu")
    void createsClearance() throws Exception {
        when(clearanceService.create(any(), any(), any(), any(), any()))
                .thenReturn(new ClearanceService.Result(TARGET_ID, true, 1));

        mvc.perform(post("/admin/menus/{id}/clearance", MENU_ID).with(csrf())
                        .param("date", "2026-12-26")
                        .param("priceSmall", "12.00")
                        .param("priceLarge", "15.00")
                        .param("rows[0].offeringId", OFFERING_ID.toString())
                        .param("rows[0].small", "4")
                        .param("rows[0].large", "7"))
                .andExpect(redirectedUrl("/admin/menus/" + TARGET_ID))
                .andExpect(flash().attribute("message", "Saldão criado e disponível para pedidos"));

        verify(clearanceService).create(eq(MENU_ID), eq(LocalDate.of(2026, 12, 26)),
                eq(List.of(new ClearanceService.LeftoverCount(OFFERING_ID, 4, 7))),
                eq(new BigDecimal("12.00")), eq(new BigDecimal("15.00")));
    }

    @Test
    @DisplayName("Tells the admin to publish when the target week is still a draft")
    void remindsToPublishDraft() throws Exception {
        when(clearanceService.create(any(), any(), any(), any(), any()))
                .thenReturn(new ClearanceService.Result(TARGET_ID, false, 1));

        mvc.perform(post("/admin/menus/{id}/clearance", MENU_ID).with(csrf())
                        .param("date", "2026-12-30").param("priceSmall", "12").param("priceLarge", "15")
                        .param("rows[0].offeringId", OFFERING_ID.toString())
                        .param("rows[0].small", "1").param("rows[0].large", "0"))
                .andExpect(flash().attribute("message", "Saldão criado; publique o cardápio desta semana para vender"));
    }

    @Test
    @DisplayName("Requires day, prices and non-negative counts")
    void rejectsIncompleteForm() throws Exception {
        mvc.perform(post("/admin/menus/{id}/clearance", MENU_ID).with(csrf())
                        .param("rows[0].offeringId", OFFERING_ID.toString())
                        .param("rows[0].small", "-1")
                        .param("rows[0].large", ""))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "date", "priceSmall", "priceLarge",
                        "rows[0].small", "rows[0].large"))
                .andExpect(content().string(containsString("Confira as quantidades")));

        verify(clearanceService, never()).create(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Shows a broken clearance rule on the form")
    void showsRuleViolation() throws Exception {
        when(clearanceService.create(any(), any(), any(), any(), any()))
                .thenThrow(new MenuRuleException(MenuRule.CLEARANCE_DAY_NOT_EMPTY));

        mvc.perform(post("/admin/menus/{id}/clearance", MENU_ID).with(csrf())
                        .param("date", "2026-12-21").param("priceSmall", "12").param("priceLarge", "15")
                        .param("rows[0].offeringId", OFFERING_ID.toString())
                        .param("rows[0].small", "1").param("rows[0].large", "0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("O saldão precisa ser num dia sem pratos no cardápio")));
    }
}
