package br.com.acerto.clientarea;

import br.com.acerto.shared.Money;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** How much of the balance the customer wants to pay now. */
@Getter
@Setter
public class ClientPaymentForm {

    @NotNull(message = "Informe o valor")
    @DecimalMin(value = "0.01", message = "O valor precisa ser maior que zero")
    @Digits(integer = Money.INTEGER_DIGITS, fraction = Money.SCALE, message = "Use no máximo duas casas decimais")
    private BigDecimal amount;
}
