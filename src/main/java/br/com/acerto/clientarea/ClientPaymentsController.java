package br.com.acerto.clientarea;

import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.payment.OnlinePayment;
import br.com.acerto.payment.OnlinePaymentRuleException;
import br.com.acerto.payment.OnlinePayments;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The customer pays their balance online (ADR-0019): chooses how much, gets the Pix code and follows
 * the payment. These pages only show what is recorded; none of them confirms anything. The client id
 * always comes from the session, and another client's payment is not found.
 */
@Controller
@RequestMapping("/client/payments")
@RequiredArgsConstructor
public class ClientPaymentsController {

    private static final String FORM_VIEW = "clientarea/payment-form";

    private final OnlinePayments payments;

    @GetMapping
    public String form(@AuthenticationPrincipal AuthenticatedUser user, Model model) {
        ClientPaymentForm form = new ClientPaymentForm();
        BigDecimal payable = payments.payable(user.requireClientId());
        form.setAmount(payable);
        model.addAttribute("form", form);
        return showForm(user.requireClientId(), payable, model);
    }

    @PostMapping
    public String start(@AuthenticationPrincipal AuthenticatedUser user,
                        @Valid @ModelAttribute("form") ClientPaymentForm form,
                        BindingResult result,
                        Model model) {
        UUID clientId = user.requireClientId();
        if (!result.hasErrors()) {
            try {
                OnlinePayment payment = payments.startPix(clientId, user.getUsername(), form.getAmount());
                return "redirect:/client/payments/" + payment.getId();
            } catch (OnlinePaymentRuleException e) {
                result.reject(e.getRule().name(), e.getRule().getMessage());
            }
        }
        return showForm(clientId, payments.payable(clientId), model);
    }

    @GetMapping("/{paymentId}")
    public String payment(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID paymentId, Model model) {
        model.addAttribute("payment", payments.get(user.requireClientId(), paymentId));
        return "clientarea/payment";
    }

    /** Only the status, for the page's script to know when to reload. */
    @GetMapping(value = "/{paymentId}/status", produces = MediaType.TEXT_PLAIN_VALUE)
    @ResponseBody
    public String status(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID paymentId) {
        OnlinePayment payment = payments.get(user.requireClientId(), paymentId);
        return payment.getStatus().name();
    }

    private String showForm(UUID clientId, BigDecimal payable, Model model) {
        model.addAttribute("payable", payable);
        model.addAttribute("open", payments.open(clientId));
        return FORM_VIEW;
    }
}
