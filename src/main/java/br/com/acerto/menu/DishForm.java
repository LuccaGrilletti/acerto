package br.com.acerto.menu;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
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

    /** Whether the dish has accompaniments; when it does not, the rows are ignored. */
    private boolean hasAccompaniments;

    /** Always at least one row, so there is a field to fill in. */
    @Valid
    private List<AccompanimentRow> accompaniments = new ArrayList<>(List.of(new AccompanimentRow()));

    /** One accompaniment; a row without a name is left out. */
    @Getter
    @Setter
    public static class AccompanimentRow {

        @Size(max = Accompaniment.NAME_MAX_LENGTH, message = "Nome muito longo")
        @Pattern(regexp = "[^,]*", message = "Use um campo para cada acompanhamento, sem vírgula")
        private String name;

        @DecimalMin(value = "0.01", message = "O preço precisa ser maior que zero; deixe em branco se já vem no prato")
        @Digits(integer = Dish.PRICE_INTEGER_DIGITS, fraction = 2, message = "Use no máximo duas casas decimais")
        private BigDecimal price;

        private boolean isNamed() {
            return name != null && !name.isBlank();
        }
    }

    @AssertTrue(message = "Informe o nome do acompanhamento ou marque \"Não\"")
    public boolean isAccompanimentsNamed() {
        return !hasAccompaniments || (accompaniments.stream().anyMatch(AccompanimentRow::isNamed)
                && accompaniments.stream().allMatch(row -> row.isNamed() || row.getPrice() == null));
    }

    @AssertTrue(message = "Há acompanhamentos repetidos")
    public boolean isAccompanimentsDistinct() {
        List<String> names = accompaniments.stream().filter(AccompanimentRow::isNamed)
                .map(row -> row.getName().strip().toLowerCase(Locale.ROOT)).toList();
        return !hasAccompaniments || names.stream().distinct().count() == names.size();
    }

    List<Accompaniment> toAccompaniments() {
        if (!hasAccompaniments) {
            return List.of();
        }
        return accompaniments.stream().filter(AccompanimentRow::isNamed)
                .map(row -> new Accompaniment(row.getName(), row.getPrice())).toList();
    }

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
        List<AccompanimentRow> rows = new ArrayList<>();
        for (Accompaniment accompaniment : dish.getAccompaniments()) {
            AccompanimentRow row = new AccompanimentRow();
            row.setName(accompaniment.name());
            row.setPrice(accompaniment.price());
            rows.add(row);
        }
        if (!rows.isEmpty()) {
            form.setHasAccompaniments(true);
            form.setAccompaniments(rows);
        }
        return form;
    }
}
