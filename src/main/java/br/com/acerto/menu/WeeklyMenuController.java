package br.com.acerto.menu;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.UUID;

@Controller
@RequestMapping("/admin/menus")
@RequiredArgsConstructor
public class WeeklyMenuController {

    private static final String LIST_VIEW = "menus/list";
    private static final String DETAIL_VIEW = "menus/detail";
    private static final String REDIRECT_TO_LIST = "redirect:/admin/menus";
    private static final String DUPLICATE_WEEK_MESSAGE = "Já existe um cardápio para esta semana";

    private final WeeklyMenuService menuService;
    private final DishService dishService;

    @GetMapping
    public String list(Model model) {
        model.addAttribute("newMenuForm", new NewMenuForm());
        return showList(model);
    }

    @PostMapping
    public String create(@Valid @ModelAttribute("newMenuForm") NewMenuForm form,
                         BindingResult result,
                         Model model,
                         RedirectAttributes redirect) {
        if (result.hasErrors()) {
            return showList(model);
        }
        WeeklyMenu menu;
        try {
            menu = menuService.createForWeekOf(form.getDay());
        } catch (DuplicateWeeklyMenuException e) {
            result.rejectValue("day", "duplicate", DUPLICATE_WEEK_MESSAGE);
            return showList(model);
        }
        redirect.addFlashAttribute("message", "Cardápio criado");
        return redirectToMenu(menu.getId());
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable UUID id, Model model) {
        model.addAttribute("offeringForm", new OfferingForm());
        return showMenu(menuService.get(id), model);
    }

    @PostMapping("/{id}/offerings")
    public String addOffering(@PathVariable UUID id,
                              @Valid @ModelAttribute("offeringForm") OfferingForm form,
                              BindingResult result,
                              Model model,
                              RedirectAttributes redirect) {
        if (result.hasErrors()) {
            return showMenu(menuService.get(id), model);
        }
        try {
            if (form.getSaleMode() == SaleMode.STOCK) {
                menuService.addStockOffering(id, form.getDate(), form.getDishId(),
                        form.getSmallQuantity(), form.getLargeQuantity());
            } else {
                menuService.addPreOrderOffering(id, form.getDate(), form.getDishId());
            }
        } catch (MenuRuleException e) {
            result.reject(e.getRule().name(), e.getRule().getMessage());
            return showMenu(menuService.get(id), model);
        }
        redirect.addFlashAttribute("message", "Prato adicionado ao cardápio");
        return redirectToMenu(id) + "#dia-" + form.getDate();
    }

    @PostMapping("/{id}/offerings/{offeringId}/remove")
    public String removeOffering(@PathVariable UUID id, @PathVariable UUID offeringId,
                                 RedirectAttributes redirect) {
        try {
            menuService.removeOffering(id, offeringId);
            redirect.addFlashAttribute("message", "Prato removido do cardápio");
        } catch (MenuRuleException e) {
            redirect.addFlashAttribute("error", e.getRule().getMessage());
        }
        return redirectToMenu(id);
    }

    /** Corrects the fixed quantities, even on a published menu (ADR-0017). */
    @PostMapping("/{id}/offerings/{offeringId}/stock")
    public String changeStock(@PathVariable UUID id, @PathVariable UUID offeringId,
                              @RequestParam(required = false) Integer small,
                              @RequestParam(required = false) Integer large,
                              RedirectAttributes redirect) {
        if (small == null || large == null) {
            redirect.addFlashAttribute("error", MenuRule.INVALID_STOCK_QUANTITIES.getMessage());
            return redirectToMenu(id);
        }
        return changeOffering(id, offeringId, "Quantidade atualizada", redirect,
                () -> menuService.changeStock(id, offeringId, small, large));
    }

    @PostMapping("/{id}/offerings/{offeringId}/close")
    public String closeSales(@PathVariable UUID id, @PathVariable UUID offeringId, RedirectAttributes redirect) {
        return changeOffering(id, offeringId, "Vendas encerradas; os pedidos já feitos continuam valendo", redirect,
                () -> menuService.closeSales(id, offeringId));
    }

    @PostMapping("/{id}/offerings/{offeringId}/reopen")
    public String reopenSales(@PathVariable UUID id, @PathVariable UUID offeringId, RedirectAttributes redirect) {
        return changeOffering(id, offeringId, "Vendas reabertas", redirect,
                () -> menuService.reopenSales(id, offeringId));
    }

    /** Sets or clears (empty fields) the promotional prices of an offering, even on a published menu. */
    @PostMapping("/{id}/offerings/{offeringId}/promotion")
    public String setPromotion(@PathVariable UUID id, @PathVariable UUID offeringId,
                               @RequestParam(required = false) BigDecimal small,
                               @RequestParam(required = false) BigDecimal large,
                               RedirectAttributes redirect) {
        try {
            menuService.setPromotionalPrices(id, offeringId, small, large);
            redirect.addFlashAttribute("message", small == null && large == null
                    ? "Promoção removida" : "Preço promocional salvo");
        } catch (MenuRuleException e) {
            redirect.addFlashAttribute("error", e.getRule().getMessage());
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", "Preço promocional inválido: use valores maiores que zero, com até duas casas decimais");
        }
        return redirectToMenu(id);
    }

    @PostMapping("/{id}/publish")
    public String publish(@PathVariable UUID id, RedirectAttributes redirect) {
        try {
            menuService.publish(id);
            redirect.addFlashAttribute("message", "Cardápio publicado");
        } catch (MenuRuleException e) {
            redirect.addFlashAttribute("error", e.getRule().getMessage());
        }
        return redirectToMenu(id);
    }

    /** Runs a change and returns to the offering; a refusal goes to the top, where the message is. */
    private static String changeOffering(UUID id, UUID offeringId, String success, RedirectAttributes redirect,
                                         Runnable change) {
        try {
            change.run();
        } catch (MenuRuleException e) {
            redirect.addFlashAttribute("error", e.getRule().getMessage());
            return redirectToMenu(id);
        }
        redirect.addFlashAttribute("message", success);
        return redirectToMenu(id) + "#prato-" + offeringId;
    }

    private String showList(Model model) {
        model.addAttribute("menus", menuService.list());
        return LIST_VIEW;
    }

    private String showMenu(WeeklyMenu menu, Model model) {
        model.addAttribute("menu", menu);
        model.addAttribute("orderedMeals", menuService.orderedMeals(menu));
        model.addAttribute("dishes", dishService.listActive());
        model.addAttribute("saleModes", SaleMode.values());
        return DETAIL_VIEW;
    }

    private static String redirectToMenu(UUID id) {
        return REDIRECT_TO_LIST + "/" + id;
    }
}
