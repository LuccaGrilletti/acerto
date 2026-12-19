package br.com.acerto.menu;

import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;

@Service
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class WeeklyMenuService {

    private static final String WEEK_CONSTRAINT = "uq_weekly_menus_week_start";

    private final WeeklyMenuRepository repository;
    private final DishService dishService;
    private final PreOrderDeadlinePolicy deadlinePolicy;

    /** Creates the draft menu of the week that contains the given day (any day, not only Monday). */
    @Transactional
    public WeeklyMenu createForWeekOf(LocalDate day) {
        LocalDate monday = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        try {
            return repository.saveAndFlush(WeeklyMenu.startingOn(monday));
        } catch (DataIntegrityViolationException e) {
            if (e.getCause() instanceof ConstraintViolationException cve
                    && WEEK_CONSTRAINT.equals(cve.getConstraintName())) {
                throw new DuplicateWeeklyMenuException(monday);
            }
            throw e;
        }
    }

    @Transactional
    public MenuOffering addStockOffering(UUID menuId, LocalDate date, UUID dishId,
                                         int smallQuantity, int largeQuantity) {
        WeeklyMenu menu = get(menuId);
        MenuOffering offering = menu.addStockOffering(date, dishService.get(dishId), smallQuantity, largeQuantity);
        repository.flush();
        return offering;
    }

    @Transactional
    public MenuOffering addPreOrderOffering(UUID menuId, LocalDate date, UUID dishId) {
        WeeklyMenu menu = get(menuId);
        MenuOffering offering = menu.addPreOrderOffering(date, dishService.get(dishId),
                deadlinePolicy.deadlineFor(date));
        repository.flush();
        return offering;
    }

    @Transactional
    public void removeOffering(UUID menuId, UUID offeringId) {
        get(menuId).removeOffering(offeringId);
    }

    @Transactional
    public void setPromotionalPrices(UUID menuId, UUID offeringId, BigDecimal small, BigDecimal large) {
        get(menuId).setPromotionalPrices(offeringId, small, large);
    }

    @Transactional
    public void publish(UUID menuId) {
        get(menuId).publish();
    }

    @Transactional(readOnly = true)
    public List<WeeklyMenu> list() {
        return repository.findAllByOrderByWeekStartDesc();
    }

    /** Returns the menu with its offerings and dishes loaded, ready to render. */
    @Transactional(readOnly = true)
    public WeeklyMenu get(UUID id) {
        return repository.findWithOfferingsById(id).orElseThrow(() -> new WeeklyMenuNotFoundException(id));
    }

    /** A deactivated dish leaves every draft menu; published menus keep it (ADR-0005). */
    @EventListener
    @Transactional
    public void onDishDeactivated(DishDeactivated event) {
        repository.findDraftsOffering(event.dishId())
                .forEach(menu -> menu.dropDishIfDraft(event.dishId()));
    }
}
