package br.com.acerto.client;

import br.com.acerto.auth.ClientLogins;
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
@RequestMapping("/admin/clients")
@RequiredArgsConstructor
public class ClientController {

    private static final String LIST_VIEW = "clients/list";
    private static final String FORM_VIEW = "clients/form";
    private static final String REDIRECT_TO_LIST = "redirect:/admin/clients";
    private static final String DUPLICATE_PHONE_MESSAGE = "Já existe um cliente com este telefone";

    private final ClientService clientService;
    private final ClientLogins clientLogins;

    @GetMapping
    public String list(Model model) {
        List<Client> clients = clientService.list();
        model.addAttribute("clients", clients);
        model.addAttribute("logins", clientLogins.emailsByClient(clients.stream().map(Client::getId).toList()));
        return LIST_VIEW;
    }

    @GetMapping("/new")
    public String newForm(Model model) {
        model.addAttribute("form", new ClientForm());
        return FORM_VIEW;
    }

    @PostMapping
    public String create(@Valid @ModelAttribute("form") ClientForm form,
                         BindingResult result,
                         RedirectAttributes redirect) {
        if (result.hasErrors()) {
            return FORM_VIEW;
        }
        try {
            clientService.register(form.getName(), form.getPhone());
        } catch (DuplicatePhoneException e) {
            rejectDuplicatePhone(result);
            return FORM_VIEW;
        }
        redirect.addFlashAttribute("message", "Cliente cadastrado");
        return REDIRECT_TO_LIST;
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable UUID id, Model model) {
        model.addAttribute("form", ClientForm.from(clientService.get(id)));
        model.addAttribute("clientId", id);
        return FORM_VIEW;
    }

    @PostMapping("/{id}")
    public String update(@PathVariable UUID id,
                         @Valid @ModelAttribute("form") ClientForm form,
                         BindingResult result,
                         Model model,
                         RedirectAttributes redirect) {
        model.addAttribute("clientId", id);
        if (result.hasErrors()) {
            return FORM_VIEW;
        }
        try {
            clientService.update(id, form.getName(), form.getPhone());
        } catch (DuplicatePhoneException e) {
            rejectDuplicatePhone(result);
            return FORM_VIEW;
        }
        redirect.addFlashAttribute("message", "Cliente atualizado");
        return REDIRECT_TO_LIST;
    }

    @PostMapping("/{id}/deactivate")
    public String deactivate(@PathVariable UUID id, RedirectAttributes redirect) {
        clientService.deactivate(id);
        redirect.addFlashAttribute("message", "Cliente desativado");
        return REDIRECT_TO_LIST;
    }

    @PostMapping("/{id}/activate")
    public String activate(@PathVariable UUID id, RedirectAttributes redirect) {
        clientService.activate(id);
        redirect.addFlashAttribute("message", "Cliente reativado");
        return REDIRECT_TO_LIST;
    }

    private static void rejectDuplicatePhone(BindingResult result) {
        result.rejectValue("phone", "duplicate", DUPLICATE_PHONE_MESSAGE);
    }
}
