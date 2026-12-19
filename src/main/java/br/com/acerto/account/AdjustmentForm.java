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

/**
 * The admin picks a direction and types a positive amount, instead of typing a negative number.
 */
@Getter
@Setter
public class AdjustmentForm {

    public enum Direction {
        INCREASE_DEBT("Aumentar o que o cliente deve"),
        DECREASE_DEBT("Diminuir o que o cliente deve");

        private final String label;

        Direction(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    @NotNull(message = "Escolha o tipo de ajuste")
    private Direction direction;

    @NotNull(message = "Informe o valor")
    @DecimalMin(value = "0.01", message = "O valor precisa ser maior que zero")
    @Digits(integer = Money.INTEGER_DIGITS, fraction = Money.SCALE, message = "Use no máximo duas casas decimais")
    private BigDecimal amount;

    @NotBlank(message = "Informe o motivo")
    @Size(max = AccountEntry.DESCRIPTION_MAX_LENGTH, message = "Motivo muito longo")
    private String reason;

    /** Positive when the debt increases, negative when it decreases. */
    BigDecimal signedAmount() {
        return direction == Direction.DECREASE_DEBT ? amount.negate() : amount;
    }
}
