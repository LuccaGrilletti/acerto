package br.com.acerto.order;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface OrderRepository extends JpaRepository<Order, UUID> {

    /** Loads items and their options in the same query, since the day's list renders all of them. */
    @EntityGraph(attributePaths = {"items", "items.options"})
    List<Order> findByDeliveryDateOrderByPlacedAt(LocalDate deliveryDate);

    @EntityGraph(attributePaths = {"items", "items.options"})
    Optional<Order> findWithItemsById(UUID id);
}
