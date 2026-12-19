package br.com.acerto.account;

import br.com.acerto.shared.Money;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** A courtesy or discount on the client's balance, by value. */
@Getter
@Setter
public class DiscountForm {

    @NotNull(message = "Informe o valor")
    @DecimalMin(value = "0.01", message = "O valor precisa ser maior que zero")
    @Digits(integer = Money.INTEGER_DIGITS, fraction = Money.SCALE, message = "Use no máximo duas casas decimais")
    private BigDecimal amount;

    @NotBlank(message = "Informe o motivo")
    @Size(max = AccountEntry.DESCRIPTION_MAX_LENGTH, message = "Motivo muito longo")
    private String reason;
}
