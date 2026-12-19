package br.com.acerto.menu;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Adds a dish to one day of a menu. Quantities matter only for stock; the pre-order deadline is
 * computed by {@link PreOrderDeadlinePolicy}, so the admin does not type it.
 */
@Getter
@Setter
public class OfferingForm {

    @NotNull(message = "Escolha o dia")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate date;

    @NotNull(message = "Escolha o prato")
    private UUID dishId;

    @NotNull(message = "Escolha como o prato será vendido")
    private SaleMode saleMode = SaleMode.STOCK;

    @Min(value = 0, message = "A quantidade não pode ser negativa")
    private Integer smallQuantity;

    @Min(value = 0, message = "A quantidade não pode ser negativa")
    private Integer largeQuantity;

    @AssertTrue(message = "Para quantidade fixa, informe P e G (zero ou mais), com pelo menos uma marmita")
    public boolean isStockQuantitiesValid() {
        if (saleMode != SaleMode.STOCK) {
            return true;
        }
        return smallQuantity != null && largeQuantity != null && smallQuantity + largeQuantity > 0;
    }
}
