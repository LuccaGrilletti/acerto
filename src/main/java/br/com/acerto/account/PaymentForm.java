package br.com.acerto.account;

import br.com.acerto.shared.Money;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
public class PaymentForm {

    @NotNull(message = "Informe o valor")
    @DecimalMin(value = "0.01", message = "O valor precisa ser maior que zero")
    @Digits(integer = Money.INTEGER_DIGITS, fraction = Money.SCALE, message = "Use no máximo duas casas decimais")
    private BigDecimal amount;

    @NotNull(message = "Escolha a forma de pagamento")
    private PaymentMethod method;

    @NotNull(message = "Informe a data do pagamento")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate paidOn;

    @Size(max = AccountEntry.DESCRIPTION_MAX_LENGTH, message = "Observação muito longa")
    private String description;
}
