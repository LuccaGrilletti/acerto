package br.com.acerto.menu;

import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class DishService {

    private static final String NAME_CONSTRAINT = "uq_dishes_name";

    private final DishRepository repository;
    private final ApplicationEventPublisher events;

    @Transactional
    public Dish register(String name, String description, BigDecimal priceSmall, BigDecimal priceLarge,
                         Set<DishOption> options) {
        return register(name, description, priceSmall, priceLarge, options, List.of());
    }

    @Transactional
    public Dish register(String name, String description, BigDecimal priceSmall, BigDecimal priceLarge,
                         Set<DishOption> options, List<Accompaniment> accompaniments) {
        return saveOrThrow(Dish.create(name, description, priceSmall, priceLarge, options, accompaniments));
    }

    @Transactional
    public Dish update(UUID id, String name, String description, BigDecimal priceSmall, BigDecimal priceLarge,
                       Set<DishOption> options, List<Accompaniment> accompaniments) {
        Dish dish = get(id);
        dish.update(name, description, priceSmall, priceLarge, options, accompaniments);
        return saveOrThrow(dish);
    }

    @Transactional
    public void deactivate(UUID id) {
        get(id).deactivate();
        events.publishEvent(new DishDeactivated(id));
    }

    @Transactional
    public void activate(UUID id) {
        get(id).activate();
    }

    @Transactional(readOnly = true)
    public List<Dish> list() {
        return repository.findAll(Sort.by("name"));
    }

    /** Names already used on any dish, suggested when typing, so the same thing keeps one spelling. */
    @Transactional(readOnly = true)
    public List<String> accompanimentNames() {
        return repository.findAccompanimentNames();
    }

    /** Dishes that can go on a menu. */
    @Transactional(readOnly = true)
    public List<Dish> listActive() {
        return repository.findByActiveTrueOrderByName();
    }

    @Transactional(readOnly = true)
    public Dish get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new DishNotFoundException(id));
    }

    private Dish saveOrThrow(Dish dish) {
        try {
            return repository.saveAndFlush(dish);
        } catch (DataIntegrityViolationException e) {
            if (e.getCause() instanceof ConstraintViolationException cve
                    && NAME_CONSTRAINT.equals(cve.getConstraintName())) {
                throw new DuplicateDishNameException(dish.getName());
            }
            throw e;
        }
    }
}
