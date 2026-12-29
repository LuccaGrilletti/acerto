package br.com.acerto.auth;

import br.com.acerto.auth.AccessLinkService.LinkDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.Optional;

/**
 * The public page behind an access link (ADR-0010): the client chooses their login e-mail and
 * password, or only a new password. Every unusable link gets the same page, whatever the reason.
 */
@Controller
@RequestMapping("/access/{token}")
@RequiredArgsConstructor
class AccessLinkController {

    private static final String FORM_VIEW = "auth/access";
    private static final String INVALID_VIEW = "auth/access-invalid";

    private final AccessLinkService service;

    @GetMapping
    String show(@PathVariable String token, Model model) {
        Optional<LinkDetails> details = service.inspect(token);
        if (details.isEmpty()) {
            throw new InvalidAccessLinkException();
        }
        model.addAttribute("token", token);
        model.addAttribute("details", details.get());
        model.addAttribute("form", new AccessForm());
        return FORM_VIEW;
    }

    @PostMapping
    String redeem(@PathVariable String token, @ModelAttribute("form") AccessForm form, BindingResult result,
                  Model model) {
        LinkDetails details = service.inspect(token).orElseThrow(InvalidAccessLinkException::new);
        model.addAttribute("token", token);
        model.addAttribute("details", details);
        validate(form, details, result);
        if (result.hasErrors()) {
            return FORM_VIEW;
        }
        try {
            service.redeem(token, form.getEmail(), form.getPassword());
        } catch (DuplicateEmailException e) {
            result.rejectValue("email", "duplicate", "Este e-mail já é usado por outra conta");
            return FORM_VIEW;
        }
        return "redirect:/login?access";
    }

    @ExceptionHandler(InvalidAccessLinkException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    String invalid() {
        return INVALID_VIEW;
    }

    private static void validate(AccessForm form, LinkDetails details, BindingResult result) {
        if (!details.passwordReset()) {
            try {
                Credentials.normalizeEmail(form.getEmail());
            } catch (IllegalArgumentException e) {
                result.rejectValue("email", "invalid", "Informe um e-mail válido, com até "
                        + Credentials.EMAIL_MAX_LENGTH + " caracteres");
            }
        }
        try {
            Credentials.checkPassword(form.getPassword(), details.currentEmail().orElse(form.getEmail()));
        } catch (WeakPasswordException e) {
            result.rejectValue("password", "weak", e.getMessage());
        }
        if (form.getPassword() != null && !form.getPassword().equals(form.getPasswordConfirmation())) {
            result.rejectValue("passwordConfirmation", "mismatch", "As senhas não conferem");
        }
    }
}
