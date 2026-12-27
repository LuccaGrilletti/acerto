package br.com.acerto.menu;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Read access to offerings for ordering. Offerings are still created and removed only through
 * {@link WeeklyMenu}; this repository never saves them.
 */
public interface MenuOfferingRepository extends JpaRepository<MenuOffering, UUID> {

    /**
     * Locks the offerings (SELECT ... FOR UPDATE) until the transaction ends, so two orders cannot
     * both take the last meals of a stock offering. Ordered by id so concurrent orders lock rows in
     * the same order and cannot deadlock. Only offering rows are locked (no fetch joins).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from MenuOffering o where o.id in :ids order by o.id")
    List<MenuOffering> lockAllByIdIn(@Param("ids") Collection<UUID> ids);

    /** Whether any menu has an offering on the day, published or not. */
    boolean existsByDate(LocalDate date);

    /** Offerings of a day that can be ordered (published menu, sales open), with all their dishes need. */
    @Query("""
            select o from MenuOffering o join fetch o.dish d left join fetch d.options
            left join fetch d.accompaniments join o.weeklyMenu m
            where o.date = :date and m.status = br.com.acerto.menu.MenuStatus.PUBLISHED
            and o.salesClosed = false
            order by d.name
            """)
    List<MenuOffering> findOrderableOn(@Param("date") LocalDate date);

    /** Offerings of published menus from a day on whose sales are open, with their dishes, by day. */
    @Query("""
            select o from MenuOffering o join fetch o.dish d join o.weeklyMenu m
            where o.date >= :from and m.status = br.com.acerto.menu.MenuStatus.PUBLISHED
            and o.salesClosed = false
            order by o.date, d.name
            """)
    List<MenuOffering> findOrderableFrom(@Param("from") LocalDate from);
}
