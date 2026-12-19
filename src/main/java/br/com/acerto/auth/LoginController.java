package br.com.acerto.auth;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** The login page, and the landing page that sends each role to its own area. */
@Controller
class LoginController {

    @GetMapping("/login")
    String login() {
        return "auth/login";
    }

    @GetMapping("/")
    String home(@AuthenticationPrincipal AuthenticatedUser user) {
        return switch (user.role()) {
            case ADMIN -> "redirect:/admin/orders";
            case CLIENT -> "redirect:/client";
        };
    }
}
