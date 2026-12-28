package br.com.acerto.clientarea;

import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.payment.OnlinePayments;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/** The customer area (ADR-0010). Takes no client id from the request: it comes from the session. */
@Controller
@RequestMapping("/client")
@RequiredArgsConstructor
public class ClientAreaController {

    private final ClientAreaService service;
    private final OnlinePayments payments;

    @GetMapping
    public String home(@AuthenticationPrincipal AuthenticatedUser user, Model model) {
        model.addAttribute("home", service.home(user));
        model.addAttribute("canPay", payments.canPay(user.requireClientId()));
        return "clientarea/home";
    }

    @GetMapping("/statement")
    public String statement(@AuthenticationPrincipal AuthenticatedUser user, Model model) {
        model.addAttribute("statement", service.statement(user));
        model.addAttribute("canPay", payments.canPay(user.requireClientId()));
        return "clientarea/statement";
    }
}
