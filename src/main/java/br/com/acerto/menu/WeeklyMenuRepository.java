package br.com.acerto.menu;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WeeklyMenuRepository extends JpaRepository<WeeklyMenu, UUID> {

    List<WeeklyMenu> findAllByOrderByWeekStartDesc();

    Optional<WeeklyMenu> findByWeekStart(LocalDate weekStart);

    /** Loads offerings and their dishes in one query, since the menu page renders all of them. */
    @EntityGraph(attributePaths = {"offerings", "offerings.dish"})
    Optional<WeeklyMenu> findWithOfferingsById(UUID id);

    @Query("""
            select distinct m from WeeklyMenu m join m.offerings o
            where m.status = br.com.acerto.menu.MenuStatus.DRAFT and o.dish.id = :dishId
            """)
    List<WeeklyMenu> findDraftsOffering(@Param("dishId") UUID dishId);
}
