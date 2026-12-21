package br.com.acerto.clientarea;

import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.order.ClientOrders;
import br.com.acerto.order.CustomerMenu;
import br.com.acerto.order.Order;
import br.com.acerto.order.OrderPreview;
import br.com.acerto.order.OrderRule;
import br.com.acerto.order.OrderRuleException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

/**
 * The customer places an order (ADR-0013): picks a day, chooses meals, reviews the total and
 * confirms. Nothing is recorded before the confirmation, and the review travels in the form, so
 * there is no state on the server between steps. The client id always comes from the session.
 */
@Controller
@RequestMapping("/client/order")
@RequiredArgsConstructor
public class ClientOrderingController {

    private static final String DAYS_VIEW = "clientarea/order-days";
    private static final String FORM_VIEW = "clientarea/order-form";
    private static final String REVIEW_VIEW = "clientarea/order-review";
    private static final Locale PT_BR = Locale.of("pt", "BR");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, dd/MM", PT_BR);

    private final ClientOrders clientOrders;

    @GetMapping
    public String days(@AuthenticationPrincipal AuthenticatedUser user, Model model) {
        model.addAttribute("days", clientOrders.orderableDays(user.requireClientId()));
        return DAYS_VIEW;
    }

    @GetMapping("/{date}")
    public String form(@AuthenticationPrincipal AuthenticatedUser user,
                       @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                       Model model) {
        model.addAttribute("form", new CustomerOrderForm());
        return showForm(user.requireClientId(), date, model);
    }

    @PostMapping("/{date}/review")
    public String review(@AuthenticationPrincipal AuthenticatedUser user,
                         @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                         @Valid @ModelAttribute("form") CustomerOrderForm form,
                         BindingResult result,
                         Model model) {
        UUID clientId = user.requireClientId();
        if (result.hasErrors()) {
            return showForm(clientId, date, model);
        }
        try {
            return showReview(clientOrders.preview(clientId, date, form.toLines()), model);
        } catch (OrderRuleException e) {
            result.reject(e.getRule().name(), e.getUserMessage());
            return showForm(clientId, date, model);
        }
    }

    /** "Alterar" on the review: back to the form with the meals already chosen. */
    @PostMapping("/{date}/edit")
    public String edit(@AuthenticationPrincipal AuthenticatedUser user,
                       @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                       @ModelAttribute("form") CustomerOrderForm form,
                       Model model) {
        return showForm(user.requireClientId(), date, model);
    }

    @PostMapping("/{date}")
    public String place(@AuthenticationPrincipal AuthenticatedUser user,
                        @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                        @Valid @ModelAttribute("form") CustomerOrderForm form,
                        BindingResult result,
                        Model model,
                        RedirectAttributes redirect) {
        UUID clientId = user.requireClientId();
        if (result.hasErrors()) {
            return showForm(clientId, date, model);
        }
        if (form.getReviewedTotal() == null) {
            // A confirmation without a review: review first.
            return review(user, date, form, result, model);
        }
        Order order;
        try {
            order = clientOrders.place(clientId, date, form.toLines(), form.getReviewedTotal());
        } catch (OrderRuleException e) {
            if (e.getRule() == OrderRule.PRICE_CHANGED) {
                model.addAttribute("notice", e.getUserMessage());
                return review(user, date, form, result, model);
            }
            result.reject(e.getRule().name(), e.getUserMessage());
            return showForm(clientId, date, model);
        }
        redirect.addFlashAttribute("message", "Pedido feito para %s: %s, anotado na sua conta."
                .formatted(order.getDeliveryDate().format(DAY), brl(order)));
        return "redirect:/client/orders";
    }

    private String showForm(UUID clientId, LocalDate date, Model model) {
        CustomerMenu menu = clientOrders.menuFor(clientId, date);
        CustomerOrderForm form = (CustomerOrderForm) model.getAttribute("form");
        form.setReviewedTotal(null);
        form.fillRowsFor(menu);
        model.addAttribute("menu", menu);
        return FORM_VIEW;
    }

    private String showReview(OrderPreview preview, Model model) {
        model.addAttribute("preview", preview);
        return REVIEW_VIEW;
    }

    /** A new formatter per call: NumberFormat is not thread-safe. */
    private static String brl(Order order) {
        return NumberFormat.getCurrencyInstance(PT_BR).format(order.getTotal()).replace('\u00A0', ' ');
    }
}
