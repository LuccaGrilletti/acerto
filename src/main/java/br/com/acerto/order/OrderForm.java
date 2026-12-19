package br.com.acerto.order;

import br.com.acerto.account.PaymentMethod;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * The admin's order form. Paying on the spot is the default: a payment method is required unless
 * "pay later" is checked.
 */
@Getter
@Setter
public class OrderForm {

    static final int ITEM_ROWS = 6;

    @NotNull(message = "Escolha o dia")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate date;

    @NotNull(message = "Escolha o cliente")
    private UUID clientId;

    private List<OrderItemForm> items = new ArrayList<>(
            IntStream.range(0, ITEM_ROWS).mapToObj(i -> new OrderItemForm()).toList());

    private boolean payLater;

    private PaymentMethod paymentMethod;

    /**
     * A new form filled from an existing order: same client, day, items and settlement choice.
     * The payment method is left for the admin to pick again. Keeps at least the usual empty rows.
     */
    static OrderForm copyOf(Order order) {
        OrderForm form = new OrderForm();
        form.setDate(order.getDeliveryDate());
        form.setClientId(order.getClientId());
        form.setPayLater(!order.isPaidOnTheSpot());
        List<OrderItemForm> rows = new ArrayList<>(order.getItems().stream().map(OrderItemForm::copyOf).toList());
        while (rows.size() < ITEM_ROWS) {
            rows.add(new OrderItemForm());
        }
        form.setItems(rows);
        return form;
    }

    @AssertTrue(message = "Adicione pelo menos um item")
    public boolean isAnyItemFilled() {
        return items.stream().anyMatch(OrderItemForm::isFilled);
    }

    @AssertTrue(message = "Confira os itens: escolha um prato válido e uma quantidade de pelo menos 1")
    public boolean isItemsValid() {
        return items.stream().allMatch(item -> item.isChoiceValid() && item.isQuantityValid());
    }

    @AssertTrue(message = "Escolha a forma de pagamento ou marque para anotar e pagar depois")
    public boolean isSettlementChosen() {
        return payLater || paymentMethod != null;
    }

    List<OrderLine> toLines() {
        return items.stream().filter(OrderItemForm::isFilled).map(OrderItemForm::toLine).toList();
    }

    Settlement toSettlement() {
        return payLater ? Settlement.payLater() : Settlement.payNow(paymentMethod);
    }
}
