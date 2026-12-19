package br.com.acerto.menu;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Set;

/**
 * Mirrors the Dish rules so the admin gets friendly messages; the entity still enforces them.
 */
@Getter
@Setter
public class DishForm {

    @NotBlank(message = "Informe o nome")
    @Size(max = Dish.NAME_MAX_LENGTH, message = "Nome muito longo")
    private String name;

    @Size(max = Dish.DESCRIPTION_MAX_LENGTH, message = "Descrição muito longa")
    private String description;

    @NotNull(message = "Informe o preço P")
    @DecimalMin(value = "0.01", message = "O preço precisa ser maior que zero")
    @Digits(integer = Dish.PRICE_INTEGER_DIGITS, fraction = 2, message = "Use no máximo duas casas decimais")
    private BigDecimal priceSmall;

    @NotNull(message = "Informe o preço G")
    @DecimalMin(value = "0.01", message = "O preço precisa ser maior que zero")
    @Digits(integer = Dish.PRICE_INTEGER_DIGITS, fraction = 2, message = "Use no máximo duas casas decimais")
    private BigDecimal priceLarge;

    private Set<DishOption> options = EnumSet.noneOf(DishOption.class);

    /** Cross-field rule, shown next to the G price. Skipped while a price is missing. */
    @AssertTrue(message = "O preço G não pode ser menor que o preço P")
    public boolean isLargeNotCheaperThanSmall() {
        return priceSmall == null || priceLarge == null || priceLarge.compareTo(priceSmall) >= 0;
    }

    static DishForm from(Dish dish) {
        DishForm form = new DishForm();
        form.setName(dish.getName());
        form.setDescription(dish.getDescription());
        form.setPriceSmall(dish.getPriceSmall());
        form.setPriceLarge(dish.getPriceLarge());
        form.setOptions(dish.getOptions().isEmpty()
                ? EnumSet.noneOf(DishOption.class)
                : EnumSet.copyOf(dish.getOptions()));
        return form;
    }
}
