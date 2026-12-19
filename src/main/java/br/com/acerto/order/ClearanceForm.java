package br.com.acerto.order;

import br.com.acerto.shared.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The clearance form: target day, single P/G price, and the admin's count of each leftover. */
@Getter
@Setter
public class ClearanceForm {

    @Getter
    @Setter
    public static class Row {
        @NotNull
        private UUID offeringId;

        @NotNull(message = "Informe a quantidade")
        @Min(value = 0, message = "Não pode ser negativa")
        private Integer small;

        @NotNull(message = "Informe a quantidade")
        @Min(value = 0, message = "Não pode ser negativa")
        private Integer large;
    }

    @NotNull(message = "Escolha o dia do saldão")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate date;

    @NotNull(message = "Informe o preço P")
    @DecimalMin(value = "0.01", message = "O preço precisa ser maior que zero")
    @Digits(integer = Money.INTEGER_DIGITS, fraction = Money.SCALE, message = "Use no máximo duas casas decimais")
    private BigDecimal priceSmall;

    @NotNull(message = "Informe o preço G")
    @DecimalMin(value = "0.01", message = "O preço precisa ser maior que zero")
    @Digits(integer = Money.INTEGER_DIGITS, fraction = Money.SCALE, message = "Use no máximo duas casas decimais")
    private BigDecimal priceLarge;

    @Valid
    private List<Row> rows = new ArrayList<>();

    static ClearanceForm from(List<ClearanceService.Leftover> leftovers) {
        ClearanceForm form = new ClearanceForm();
        leftovers.forEach(leftover -> {
            Row row = new Row();
            row.setOfferingId(leftover.offering().getId());
            row.setSmall(Math.toIntExact(leftover.small()));
            row.setLarge(Math.toIntExact(leftover.large()));
            form.getRows().add(row);
        });
        return form;
    }

    List<ClearanceService.LeftoverCount> toCounts() {
        return rows.stream()
                .map(row -> new ClearanceService.LeftoverCount(row.getOfferingId(), row.getSmall(), row.getLarge()))
                .toList();
    }
}
