package br.com.acerto.menu;

import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DishRepository extends JpaRepository<Dish, UUID> {

    /** Loads the options and accompaniments in the same query, since views render them outside the transaction. */
    @Override
    @EntityGraph(attributePaths = {"options", "accompaniments"})
    List<Dish> findAll(Sort sort);

    @Override
    @EntityGraph(attributePaths = {"options", "accompaniments"})
    Optional<Dish> findById(UUID id);

    List<Dish> findByActiveTrueOrderByName();

    @Query("select distinct a.name from Dish d join d.accompaniments a order by a.name")
    List<String> findAccompanimentNames();
}
