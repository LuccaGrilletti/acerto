package br.com.acerto.order;

import br.com.acerto.account.AccountRuleException;
import br.com.acerto.account.PaymentMethod;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientService;
import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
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
import java.text.NumberFormat;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin/orders")
@RequiredArgsConstructor
public class OrderController {

    private static final String LIST_VIEW = "orders/list";
    private static final String UNSETTLED_VIEW = "orders/unsettled";
    private static final String REDIRECT_TO_UNSETTLED = "redirect:/admin/orders/unsettled";
    private static final String FORM_VIEW = "orders/form";

    private final OrderService orderService;
    private final ClientService clientService;
    private final Clock clock;

    /** How many meals of a dish and size the kitchen must make on the day. */
    public record ProductionLine(String dishName, MealSize size, long quantity) {
    }

    @GetMapping
    public String list(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                       Model model) {
        LocalDate day = date != null ? date : LocalDate.now(clock);
        List<Order> orders = orderService.listOn(day);
        Map<UUID, OrderCancellation> cancellations = orderService.cancellationsOf(
                orders.stream().map(Order::getId).toList());
        model.addAttribute("date", day);
        model.addAttribute("orders", orders);
        model.addAttribute("cancellations", cancellations);
        model.addAttribute("pickups", orderService.pickupsOf(orders.stream().map(Order::getId).toList()));
        model.addAttribute("unsettledCount", orderService.unsettled().size());
        model.addAttribute("discounts", orderService.discountsOf(orders.stream().map(Order::getId).toList()));
        model.addAttribute("clientNames", clientService.list().stream()
                .collect(Collectors.toMap(Client::getId, Client::getName)));
        model.addAttribute("production", production(orders.stream()
                .filter(order -> !cancellations.containsKey(order.getId()))
                .toList()));
        return LIST_VIEW;
    }

    /**
     * New order form. With {@code from}, it starts as a copy of that order (same client, day and
     * items) for the admin to edit before confirming; the original is not changed.
     */
    @GetMapping("/new")
    public String newForm(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                          @RequestParam(required = false) UUID from,
                          Model model) {
        OrderForm form;
        if (from != null) {
            form = OrderForm.copyOf(orderService.get(from));
        } else {
            form = new OrderForm();
            form.setDate(date != null ? date : LocalDate.now(clock));
        }
        model.addAttribute("form", form);
        return showForm(form.getDate(), model);
    }

    /**
     * The queue of orders whose customer deadline passed with neither a pickup nor a cancellation
     * (ADR-0012): the admin checks who picked up and confirms or cancels each one.
     */
    @GetMapping("/unsettled")
    public String unsettled(Model model) {
        List<Order> orders = orderService.unsettled();
        model.addAttribute("orders", orders);
        model.addAttribute("clientNames", clientService.list().stream()
                .collect(Collectors.toMap(Client::getId, Client::getName)));
        return UNSETTLED_VIEW;
    }

    @PostMapping("/{id}/pickup")
    public String confirmPickup(@PathVariable UUID id, RedirectAttributes redirect) {
        try {
            orderService.confirmPickup(id);
            redirect.addFlashAttribute("message", "Retirada registrada");
        } catch (OrderRuleException e) {
            redirect.addFlashAttribute("error", e.getUserMessage());
        }
        return REDIRECT_TO_UNSETTLED;
    }

    @PostMapping("/{id}/cancel")
    public String cancel(@PathVariable UUID id,
                         @RequestParam(required = false) String reason,
                         @RequestParam(required = false) String from,
                         RedirectAttributes redirect) {
        Order order = orderService.get(id);
        try {
            orderService.cancel(id, reason);
            redirect.addFlashAttribute("message", order.isPaidOnTheSpot()
                    ? "Pedido cancelado; o valor pago continua na conta do cliente (abate a dívida ou vira crédito)"
                    : "Pedido cancelado; cobrança retirada da conta");
        } catch (OrderRuleException e) {
            redirect.addFlashAttribute("error", e.getUserMessage());
        }
        // Only a fixed value is accepted, so the parameter cannot redirect anywhere else.
        return "unsettled".equals(from) ? REDIRECT_TO_UNSETTLED : "redirect:/admin/orders?date=" + order.getDeliveryDate();
    }

    @PostMapping
    public String place(@Valid @ModelAttribute("form") OrderForm form,
                        BindingResult result,
                        Model model,
                        RedirectAttributes redirect) {
        if (result.hasErrors()) {
            return showForm(form.getDate(), model);
        }
        Order order;
        try {
            order = orderService.placeByAdmin(form.getClientId(), form.getDate(), form.toLines(), form.toSettlement());
        } catch (OrderRuleException e) {
            result.reject(e.getRule().name(), e.getUserMessage());
            return showForm(form.getDate(), model);
        }
        String total = NumberFormat.getCurrencyInstance(Locale.of("pt", "BR")).format(order.getTotal())
                .replace(' ', ' ');
        redirect.addFlashAttribute("message", (order.isPaidOnTheSpot() ? "Pedido lançado e pago: " : "Pedido anotado na conta: ") + total);
        return "redirect:/admin/orders?date=" + order.getDeliveryDate();
    }

    /** A courtesy or discount on one order, by value; the order stays active. */
    @PostMapping("/{id}/discounts")
    public String grantDiscount(@PathVariable UUID id,
                                @RequestParam(required = false) BigDecimal amount,
                                @RequestParam(required = false) String reason,
                                RedirectAttributes redirect) {
        Order order = orderService.get(id);
        try {
            if (amount == null) {
                throw new IllegalArgumentException("Amount is required");
            }
            orderService.grantDiscount(id, amount, reason);
            redirect.addFlashAttribute("message", "Desconto registrado no pedido");
        } catch (OrderRuleException e) {
            redirect.addFlashAttribute("error", e.getUserMessage());
        } catch (AccountRuleException e) {
            redirect.addFlashAttribute("error", e.getRule().getMessage());
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", "Informe um valor maior que zero, com até duas casas decimais");
        }
        return "redirect:/admin/orders?date=" + order.getDeliveryDate();
    }

    private String showForm(LocalDate date, Model model) {
        model.addAttribute("availability", date == null ? List.of() : orderService.availabilityOn(date));
        model.addAttribute("clients", clientService.list().stream().filter(Client::isActive).toList());
        model.addAttribute("sizes", MealSize.values());
        model.addAttribute("dishOptions", DishOption.values());
        model.addAttribute("paymentMethods", PaymentMethod.values());
        return FORM_VIEW;
    }

    private static List<ProductionLine> production(List<Order> orders) {
        record Key(String dishName, MealSize size) {
        }
        Map<Key, Long> totals = orders.stream()
                .flatMap(order -> order.getItems().stream())
                .collect(Collectors.groupingBy(item -> new Key(item.getDishName(), item.getSize()),
                        Collectors.summingLong(OrderItem::getQuantity)));
        return totals.entrySet().stream()
                .map(e -> new ProductionLine(e.getKey().dishName(), e.getKey().size(), e.getValue()))
                .sorted(Comparator.comparing(ProductionLine::dishName).thenComparing(ProductionLine::size))
                .toList();
    }
}
