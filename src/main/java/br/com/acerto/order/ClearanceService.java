package br.com.acerto.order;

import br.com.acerto.menu.Dish;
import br.com.acerto.menu.MealSize;
import br.com.acerto.menu.MenuOffering;
import br.com.acerto.menu.MenuOfferingRepository;
import br.com.acerto.menu.MenuRule;
import br.com.acerto.menu.MenuRuleException;
import br.com.acerto.menu.SaleMode;
import br.com.acerto.menu.WeeklyMenu;
import br.com.acerto.menu.WeeklyMenuRepository;
import br.com.acerto.menu.WeeklyMenuService;
import br.com.acerto.shared.Money;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Clearance sale ("saldão", ADR-0009): the leftovers of a week's stock offerings move to an empty
 * day, sold at a single P/G price. Lives on the order side because leftovers depend on what was
 * ordered.
 */
@Service
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class ClearanceService {

    private final WeeklyMenuService menuService;
    private final WeeklyMenuRepository menuRepository;
    private final MenuOfferingRepository offeringRepository;
    private final OrderItemRepository itemRepository;

    /** What is left of one stock offering: registered stock minus active orders. */
    public record Leftover(MenuOffering offering, long small, long large) {
    }

    /** The admin's count of what is really left of one offering (fixes registration mistakes). */
    public record LeftoverCount(UUID offeringId, int small, int large) {
    }

    /** One size of one offering. */
    private record Bucket(UUID offeringId, MealSize size) {
    }

    /** Leftovers counted for one dish across the week. */
    private static final class DishTotal {
        private final Dish dish;
        private int small;
        private int large;

        private DishTotal(Dish dish) {
            this.dish = dish;
        }
    }

    /** Where the clearance ended up, and whether it can already be ordered. */
    public record Result(UUID menuId, boolean published, int offerings) {
    }

    /** Leftovers of every stock offering of a menu, by day and dish. Pre-orders have none. */
    @Transactional(readOnly = true)
    public List<Leftover> leftoversOf(UUID sourceMenuId) {
        List<MenuOffering> stock = menuService.get(sourceMenuId).getOfferings().stream()
                .filter(o -> o.getSaleMode() == SaleMode.STOCK)
                .sorted(Comparator.comparing(MenuOffering::getDate).thenComparing(o -> o.getDish().getName()))
                .toList();
        Map<Bucket, Long> ordered = ordered(stock.stream().map(MenuOffering::getId).toList());
        return stock.stream()
                .map(o -> new Leftover(o,
                        Math.max(0, o.getSmallQuantity() - orderedOf(ordered, o, MealSize.SMALL)),
                        Math.max(0, o.getLargeQuantity() - orderedOf(ordered, o, MealSize.LARGE))))
                .toList();
    }

    /**
     * Creates the clearance on {@code date}, which must have no offerings. For each counted offering,
     * its registered stock becomes exactly what was ordered (the leftovers leave it, so they cannot be
     * sold twice) and the counted leftovers, summed per dish, become clearance offerings at the given
     * prices. The target week's menu is created and published when it does not exist; an existing
     * draft stays a draft. Source offerings are locked, like when placing an order.
     */
    @Transactional
    public Result create(UUID sourceMenuId, LocalDate date, List<LeftoverCount> counts,
                         BigDecimal priceSmall, BigDecimal priceLarge) {
        Money.requirePositive(priceSmall, "Clearance price P");
        Money.requirePositive(priceLarge, "Clearance price G");
        if (offeringRepository.existsByDate(date)) {
            throw new MenuRuleException(MenuRule.CLEARANCE_DAY_NOT_EMPTY);
        }
        if (counts.stream().anyMatch(c -> c.small() < 0 || c.large() < 0)) {
            throw new MenuRuleException(MenuRule.CLEARANCE_INVALID_QUANTITY);
        }

        Set<UUID> ids = counts.stream().map(LeftoverCount::offeringId).collect(Collectors.toSet());
        if (ids.size() != counts.size()) {
            // The same offering twice would count its leftovers twice.
            throw new MenuRuleException(MenuRule.OFFERING_NOT_FOUND);
        }
        Map<UUID, MenuOffering> offerings = offeringRepository.lockAllByIdIn(ids).stream()
                .collect(Collectors.toMap(MenuOffering::getId, Function.identity()));
        if (offerings.size() != ids.size()
                || offerings.values().stream().anyMatch(o -> !o.getMenuId().equals(sourceMenuId))) {
            throw new MenuRuleException(MenuRule.OFFERING_NOT_FOUND);
        }
        Map<Bucket, Long> ordered = ordered(ids);

        Map<UUID, DishTotal> perDish = new LinkedHashMap<>();
        for (LeftoverCount count : counts) {
            MenuOffering offering = offerings.get(count.offeringId());
            offering.reduceStockTo(Math.toIntExact(orderedOf(ordered, offering, MealSize.SMALL)),
                    Math.toIntExact(orderedOf(ordered, offering, MealSize.LARGE)));
            DishTotal total = perDish.computeIfAbsent(offering.getDish().getId(), id -> new DishTotal(offering.getDish()));
            total.small += count.small();
            total.large += count.large();
        }
        perDish.values().removeIf(total -> total.small + total.large == 0);
        if (perDish.isEmpty()) {
            throw new MenuRuleException(MenuRule.CLEARANCE_EMPTY);
        }

        LocalDate monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        WeeklyMenu target = menuRepository.findByWeekStart(monday).orElse(null);
        boolean created = target == null;
        if (created) {
            target = menuRepository.save(WeeklyMenu.startingOn(monday));
        }
        for (DishTotal total : perDish.values()) {
            target.addClearanceOffering(date, total.dish, total.small, total.large, priceSmall, priceLarge);
        }
        if (created) {
            target.publish();
        }
        menuRepository.flush();
        return new Result(target.getId(), !target.isDraft(), perDish.size());
    }

    private Map<Bucket, Long> ordered(Collection<UUID> offeringIds) {
        if (offeringIds.isEmpty()) {
            return Map.of();
        }
        return itemRepository.sumOrderedByOffering(offeringIds).stream().collect(Collectors.toMap(
                q -> new Bucket(q.getOfferingId(), q.getSize()), OrderItemRepository.OrderedQuantity::getQuantity));
    }

    private static long orderedOf(Map<Bucket, Long> ordered, MenuOffering offering, MealSize size) {
        return ordered.getOrDefault(new Bucket(offering.getId(), size), 0L);
    }
}
