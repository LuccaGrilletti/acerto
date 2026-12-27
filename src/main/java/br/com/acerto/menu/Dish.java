package br.com.acerto.menu;

import br.com.acerto.shared.Money;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A dish in the catalog. Weekly menus pick dishes from here; orders snapshot name and price,
 * so editing a dish never rewrites history. Dishes are deactivated, never deleted.
 */
@Entity
@Table(name = "dishes")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class Dish {

    static final int NAME_MAX_LENGTH = 120;
    static final int DESCRIPTION_MAX_LENGTH = 500;
    static final int PRICE_INTEGER_DIGITS = Money.INTEGER_DIGITS;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = NAME_MAX_LENGTH)
    private String name;

    @Column(length = DESCRIPTION_MAX_LENGTH)
    private String description;

    @Column(name = "price_small", nullable = false, precision = 10, scale = 2)
    private BigDecimal priceSmall;

    @Column(name = "price_large", nullable = false, precision = 10, scale = 2)
    private BigDecimal priceLarge;

    @Column(nullable = false)
    private boolean active;

    @ElementCollection
    @CollectionTable(name = "dish_options", joinColumns = @JoinColumn(name = "dish_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "dish_option", nullable = false, length = 30)
    @Getter(AccessLevel.NONE)
    private Set<DishOption> options = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "dish_accompaniments", joinColumns = @JoinColumn(name = "dish_id"))
    @Getter(AccessLevel.NONE)
    private Set<Accompaniment> accompaniments = new HashSet<>();

    private Dish(String name, String description, BigDecimal priceSmall, BigDecimal priceLarge,
                 Set<DishOption> options, Collection<Accompaniment> accompaniments) {
        apply(name, description, priceSmall, priceLarge, options, accompaniments);
        this.active = true;
    }

    public static Dish create(String name, String description, BigDecimal priceSmall, BigDecimal priceLarge,
                              Set<DishOption> options) {
        return create(name, description, priceSmall, priceLarge, options, List.of());
    }

    public static Dish create(String name, String description, BigDecimal priceSmall, BigDecimal priceLarge,
                              Set<DishOption> options, Collection<Accompaniment> accompaniments) {
        return new Dish(name, description, priceSmall, priceLarge, options, accompaniments);
    }

    public void update(String name, String description, BigDecimal priceSmall, BigDecimal priceLarge,
                       Set<DishOption> options, Collection<Accompaniment> accompaniments) {
        apply(name, description, priceSmall, priceLarge, options, accompaniments);
    }

    public void deactivate() {
        this.active = false;
    }

    public void activate() {
        this.active = true;
    }

    public Set<DishOption> getOptions() {
        return Collections.unmodifiableSet(options);
    }

    public boolean allows(DishOption option) {
        return options.contains(option);
    }

    /** The ones that come with the dish first, then the extras, by name. */
    public List<Accompaniment> getAccompaniments() {
        return accompaniments.stream()
                .sorted(Comparator.comparing(Accompaniment::included).reversed()
                        .thenComparing(Accompaniment::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public Optional<Accompaniment> accompaniment(String name) {
        return accompaniments.stream().filter(a -> a.name().equals(name)).findFirst();
    }

    public BigDecimal priceFor(MealSize size) {
        return switch (size) {
            case SMALL -> priceSmall;
            case LARGE -> priceLarge;
        };
    }

    /** Validates everything first, so a rejected update leaves the dish untouched. */
    private void apply(String name, String description, BigDecimal priceSmall, BigDecimal priceLarge,
                       Set<DishOption> options, Collection<Accompaniment> accompaniments) {
        String validName = requireName(name);
        String validDescription = normalizeDescription(description);
        BigDecimal validSmall = requirePrice(priceSmall, "Small price");
        BigDecimal validLarge = requirePrice(priceLarge, "Large price");
        if (validLarge.compareTo(validSmall) < 0) {
            throw new IllegalArgumentException("Large price must not be lower than small price");
        }
        Set<DishOption> validOptions = options == null || options.isEmpty()
                ? EnumSet.noneOf(DishOption.class)
                : EnumSet.copyOf(options);
        if (accompaniments.stream().map(a -> a.name().toLowerCase(Locale.ROOT)).distinct().count()
                != accompaniments.size()) {
            throw new IllegalArgumentException("Accompaniment names must not repeat");
        }
        Set<Accompaniment> validAccompaniments = Set.copyOf(accompaniments);

        this.name = validName;
        this.description = validDescription;
        this.priceSmall = validSmall;
        this.priceLarge = validLarge;
        this.options.clear();
        this.options.addAll(validOptions);
        this.accompaniments.clear();
        this.accompaniments.addAll(validAccompaniments);
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Name is required");
        }
        String stripped = name.strip();
        if (stripped.length() > NAME_MAX_LENGTH) {
            throw new IllegalArgumentException("Name is too long");
        }
        return stripped;
    }

    private static String normalizeDescription(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        String stripped = description.strip();
        if (stripped.length() > DESCRIPTION_MAX_LENGTH) {
            throw new IllegalArgumentException("Description is too long");
        }
        return stripped;
    }

    private static BigDecimal requirePrice(BigDecimal price, String label) {
        return Money.requirePositive(price, label);
    }
}
