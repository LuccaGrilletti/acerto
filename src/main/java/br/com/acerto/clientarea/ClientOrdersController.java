package br.com.acerto.clientarea;

import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.order.ClientOrders;
import br.com.acerto.order.OrderRuleException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/**
 * The customer's orders (ADR-0012): "Retirei" and "Cancelar". The client id always comes from the
 * session; the order id from the URL is checked against it by the service.
 */
@Controller
@RequestMapping("/client/orders")
@RequiredArgsConstructor
public class ClientOrdersController {

    private static final String REDIRECT_TO_LIST = "redirect:/client/orders";

    private final ClientOrders clientOrders;

    @GetMapping
    public String list(@AuthenticationPrincipal AuthenticatedUser user, Model model) {
        model.addAttribute("orders", clientOrders.list(user.requireClientId()));
        return "clientarea/orders";
    }

    @PostMapping("/{orderId}/pickup")
    public String confirmPickup(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID orderId,
                                RedirectAttributes redirect) {
        try {
            clientOrders.confirmPickup(user.requireClientId(), orderId);
            redirect.addFlashAttribute("message", "Retirada confirmada. Bom apetite!");
        } catch (OrderRuleException e) {
            redirect.addFlashAttribute("error", e.getUserMessage());
        }
        return REDIRECT_TO_LIST;
    }

    @PostMapping("/{orderId}/cancel")
    public String cancel(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID orderId,
                         RedirectAttributes redirect) {
        try {
            clientOrders.cancel(user.requireClientId(), orderId);
            redirect.addFlashAttribute("message", "Pedido cancelado. Se você já tinha pago, o valor fica na sua conta: abate o que você deve ou vira crédito.");
        } catch (OrderRuleException e) {
            redirect.addFlashAttribute("error", e.getUserMessage());
        }
        return REDIRECT_TO_LIST;
    }
}
