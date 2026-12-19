package br.com.acerto.order;

import br.com.acerto.menu.MenuRuleException;
import br.com.acerto.menu.WeeklyMenuService;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Builds a clearance sale ("saldão") from the leftovers of one weekly menu. */
@Controller
@RequestMapping("/admin/menus/{menuId}/clearance")
@RequiredArgsConstructor
public class ClearanceController {

    private static final String VIEW = "menus/clearance";

    private final ClearanceService clearanceService;
    private final WeeklyMenuService menuService;

    @GetMapping
    public String form(@PathVariable UUID menuId, Model model) {
        model.addAttribute("form", ClearanceForm.from(clearanceService.leftoversOf(menuId)));
        return show(menuId, model);
    }

    @PostMapping
    public String create(@PathVariable UUID menuId,
                         @Valid @ModelAttribute("form") ClearanceForm form,
                         BindingResult result,
                         Model model,
                         RedirectAttributes redirect) {
        if (result.hasErrors()) {
            return show(menuId, model);
        }
        ClearanceService.Result created;
        try {
            created = clearanceService.create(menuId, form.getDate(), form.toCounts(),
                    form.getPriceSmall(), form.getPriceLarge());
        } catch (MenuRuleException e) {
            result.reject(e.getRule().name(), e.getRule().getMessage());
            return show(menuId, model);
        }
        redirect.addFlashAttribute("message", created.published()
                ? "Saldão criado e disponível para pedidos"
                : "Saldão criado; publique o cardápio desta semana para vender");
        return "redirect:/admin/menus/" + created.menuId();
    }

    private String show(UUID menuId, Model model) {
        model.addAttribute("menu", menuService.get(menuId));
        Map<UUID, ClearanceService.Leftover> leftovers = clearanceService.leftoversOf(menuId).stream()
                .collect(Collectors.toMap(l -> l.offering().getId(), Function.identity()));
        model.addAttribute("leftovers", leftovers);
        return VIEW;
    }
}
