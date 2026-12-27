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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/admin/dishes")
@RequiredArgsConstructor
public class DishController {

    private static final String LIST_VIEW = "dishes/list";
    private static final String FORM_VIEW = "dishes/form";
    private static final String REDIRECT_TO_LIST = "redirect:/admin/dishes";
    private static final String DUPLICATE_NAME_MESSAGE = "Já existe um prato com este nome";

    private final DishService dishService;

    /** Every view of this controller can list the available modifiers. */
    @ModelAttribute("allOptions")
    public DishOption[] allOptions() {
        return DishOption.values();
    }

    /** Suggestions for the accompaniment names of the form. */
    @ModelAttribute("accompanimentNames")
    public List<String> accompanimentNames() {
        return dishService.accompanimentNames();
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("dishes", dishService.list());
        return LIST_VIEW;
    }

    @GetMapping("/new")
    public String newForm(Model model) {
        model.addAttribute("form", new DishForm());
        return FORM_VIEW;
    }

    @PostMapping
    public String create(@Valid @ModelAttribute("form") DishForm form,
                         BindingResult result,
                         RedirectAttributes redirect) {
        if (result.hasErrors()) {
            return FORM_VIEW;
        }
        try {
            dishService.register(form.getName(), form.getDescription(),
                    form.getPriceSmall(), form.getPriceLarge(), form.getOptions(), form.toAccompaniments());
        } catch (DuplicateDishNameException e) {
            rejectDuplicateName(result);
            return FORM_VIEW;
        }
        redirect.addFlashAttribute("message", "Prato cadastrado");
        return REDIRECT_TO_LIST;
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        model.addAttribute("form", DishForm.from(dishService.get(id)));
        model.addAttribute("dishId", id);
        return FORM_VIEW;
    }

    @PostMapping("/{id}")
    public String update(@PathVariable UUID id,
                         @Valid @ModelAttribute("form") DishForm form,
                         BindingResult result,
                         Model model,
                         RedirectAttributes redirect) {
        model.addAttribute("dishId", id);
        if (result.hasErrors()) {
            return FORM_VIEW;
        }
        try {
            dishService.update(id, form.getName(), form.getDescription(),
                    form.getPriceSmall(), form.getPriceLarge(), form.getOptions(), form.toAccompaniments());
        } catch (DuplicateDishNameException e) {
            rejectDuplicateName(result);
            return FORM_VIEW;
        }
        redirect.addFlashAttribute("message", "Prato atualizado");
        return REDIRECT_TO_LIST;
    }

    @PostMapping("/{id}/deactivate")
    public String deactivate(@PathVariable UUID id, RedirectAttributes redirect) {
        dishService.deactivate(id);
        redirect.addFlashAttribute("message", "Prato desativado");
        return REDIRECT_TO_LIST;
    }

    @PostMapping("/{id}/activate")
    public String activate(@PathVariable UUID id, RedirectAttributes redirect) {
        dishService.activate(id);
        redirect.addFlashAttribute("message", "Prato reativado");
        return REDIRECT_TO_LIST;
    }

    private static void rejectDuplicateName(BindingResult result) {
        result.rejectValue("name", "duplicate", DUPLICATE_NAME_MESSAGE);
    }
}
