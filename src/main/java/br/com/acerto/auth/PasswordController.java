package br.com.acerto.auth;

import br.com.acerto.auth.PasswordChangeService.Origin;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/** The page where any logged-in user changes their own password (ADR-0015). */
@Controller
@RequestMapping("/password")
@RequiredArgsConstructor
class PasswordController {

    private static final String VIEW = "auth/password";

    private final PasswordChangeService service;

    @GetMapping
    String show(@ModelAttribute("form") PasswordForm form) {
        return VIEW;
    }

    @PostMapping
    String change(@AuthenticationPrincipal AuthenticatedUser user, @ModelAttribute("form") PasswordForm form,
                  BindingResult result, HttpServletRequest request) {
        if (form.getNewPassword() == null || !form.getNewPassword().equals(form.getNewPasswordConfirmation())) {
            result.rejectValue("newPasswordConfirmation", "mismatch", "As senhas não conferem");
            return VIEW;
        }
        try {
            service.change(user, form.getCurrentPassword(), form.getNewPassword(),
                    new Origin(request.getRemoteAddr(), request.getSession().getId()));
        } catch (WeakPasswordException e) {
            result.rejectValue("newPassword", "weak", e.getMessage());
        } catch (WrongPasswordException e) {
            result.rejectValue("currentPassword", "wrong", "Senha atual incorreta");
        } catch (TooManyLoginAttemptsException e) {
            result.rejectValue("currentPassword", "throttled",
                    "Muitas tentativas. Aguarde alguns minutos e tente novamente");
        }
        return result.hasErrors() ? VIEW : "redirect:/password?changed";
    }
}
