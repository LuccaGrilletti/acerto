package br.com.acerto.account;

import br.com.acerto.client.Client;
import br.com.acerto.client.ClientService;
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
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Controller
@RequestMapping("/admin/accounts")
@RequiredArgsConstructor
public class AccountController {

    private static final String LIST_VIEW = "accounts/list";
    private static final String STATEMENT_VIEW = "accounts/statement";
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final ClientAccount account;
    private final ClientService clientService;
    private final Clock clock;

    /** One row of the overview: a client and what they owe (negative is credit). */
    public record AccountSummary(Client client, BigDecimal balance) {
    }

    @GetMapping
    public String list(Model model) {
        Map<UUID, BigDecimal> balances = account.balances();
        List<AccountSummary> summaries = clientService.list().stream()
                .map(client -> new AccountSummary(client, balances.getOrDefault(client.getId(), ZERO)))
                .toList();
        BigDecimal totalOwed = summaries.stream()
                .map(AccountSummary::balance)
                .filter(balance -> balance.signum() > 0)
                .reduce(ZERO, BigDecimal::add);
        model.addAttribute("summaries", summaries);
        model.addAttribute("totalOwed", totalOwed);
        return LIST_VIEW;
    }

    @GetMapping("/{clientId}")
    public String statement(@PathVariable UUID clientId, Model model) {
        PaymentForm paymentForm = new PaymentForm();
        paymentForm.setPaidOn(LocalDate.now(clock));
        model.addAttribute("paymentForm", paymentForm);
        model.addAttribute("adjustmentForm", new AdjustmentForm());
        return showStatement(clientId, model);
    }

    @PostMapping("/{clientId}/payments")
    public String receivePayment(@PathVariable UUID clientId,
                                 @Valid @ModelAttribute("paymentForm") PaymentForm form,
                                 BindingResult result,
                                 Model model,
                                 RedirectAttributes redirect) {
        if (!result.hasErrors()) {
            try {
                account.receivePayment(clientId, form.getAmount(), form.getMethod(), form.getPaidOn(),
                        form.getDescription());
                redirect.addFlashAttribute("message", "Pagamento registrado");
                return redirectToStatement(clientId);
            } catch (AccountRuleException e) {
                result.reject(e.getRule().name(), e.getRule().getMessage());
            }
        }
        model.addAttribute("adjustmentForm", new AdjustmentForm());
        return showStatement(clientId, model);
    }

    @PostMapping("/{clientId}/adjustments")
    public String adjust(@PathVariable UUID clientId,
                         @Valid @ModelAttribute("adjustmentForm") AdjustmentForm form,
                         BindingResult result,
                         Model model,
                         RedirectAttributes redirect) {
        if (!result.hasErrors()) {
            try {
                account.adjust(clientId, form.signedAmount(), form.getReason());
                redirect.addFlashAttribute("message", "Ajuste registrado");
                return redirectToStatement(clientId);
            } catch (AccountRuleException e) {
                result.reject(e.getRule().name(), e.getRule().getMessage());
            }
        }
        PaymentForm paymentForm = new PaymentForm();
        paymentForm.setPaidOn(LocalDate.now(clock));
        model.addAttribute("paymentForm", paymentForm);
        return showStatement(clientId, model);
    }

    @PostMapping("/{clientId}/discounts")
    public String grantDiscount(@PathVariable UUID clientId,
                                @Valid @ModelAttribute("discountForm") DiscountForm form,
                                BindingResult result,
                                Model model,
                                RedirectAttributes redirect) {
        if (!result.hasErrors()) {
            try {
                account.grantDiscount(clientId, form.getAmount(), form.getReason());
                redirect.addFlashAttribute("message", "Desconto registrado");
                return redirectToStatement(clientId);
            } catch (AccountRuleException e) {
                result.reject(e.getRule().name(), e.getRule().getMessage());
            }
        }
        return showStatement(clientId, model);
    }

    @PostMapping("/{clientId}/entries/{entryId}/reverse")
    public String reverse(@PathVariable UUID clientId,
                          @PathVariable UUID entryId,
                          @RequestParam(required = false) String reason,
                          RedirectAttributes redirect) {
        try {
            account.reverse(clientId, entryId, reason);
            redirect.addFlashAttribute("message", "Lançamento estornado");
        } catch (AccountRuleException e) {
            redirect.addFlashAttribute("error", e.getRule().getMessage());
        }
        return redirectToStatement(clientId);
    }

    private String showStatement(UUID clientId, Model model) {
        if (!model.containsAttribute("paymentForm")) {
            PaymentForm paymentForm = new PaymentForm();
            paymentForm.setPaidOn(LocalDate.now(clock));
            model.addAttribute("paymentForm", paymentForm);
        }
        if (!model.containsAttribute("adjustmentForm")) {
            model.addAttribute("adjustmentForm", new AdjustmentForm());
        }
        if (!model.containsAttribute("discountForm")) {
            model.addAttribute("discountForm", new DiscountForm());
        }
        model.addAttribute("client", clientService.get(clientId));
        model.addAttribute("statement", account.statement(clientId));
        model.addAttribute("paymentMethods", PaymentMethod.values());
        model.addAttribute("directions", AdjustmentForm.Direction.values());
        return STATEMENT_VIEW;
    }

    private static String redirectToStatement(UUID clientId) {
        return "redirect:/admin/accounts/" + clientId;
    }
}
