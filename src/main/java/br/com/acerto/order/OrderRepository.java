package br.com.acerto.order;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface OrderRepository extends JpaRepository<Order, UUID> {

    /** Loads items with their options and accompaniments in the same query, since the day's list renders all of them. */
    @EntityGraph(attributePaths = {"items", "items.options", "items.accompaniments"})
    List<Order> findByDeliveryDateOrderByPlacedAt(LocalDate deliveryDate);

    @EntityGraph(attributePaths = {"items", "items.options", "items.accompaniments"})
    Optional<Order> findWithItemsById(UUID id);

    /**
     * Locks the order row until the transaction ends, so cancelling and confirming a pickup of the
     * same order are serialized: one sees the other's record and refuses.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.id = :id")
    Optional<Order> lockById(@Param("id") UUID id);

    /** A customer's orders delivered on or after {@code from}, most recent day first. */
    @EntityGraph(attributePaths = {"items", "items.options", "items.accompaniments"})
    List<Order> findByClientIdAndDeliveryDateGreaterThanEqualOrderByDeliveryDateDescPlacedAtDesc(UUID clientId,
                                                                                                LocalDate from);

    /** Orders up to {@code lastDay} with neither a cancellation nor a pickup: the admin's queue. */
    @EntityGraph(attributePaths = {"items", "items.options", "items.accompaniments"})
    @Query("""
            select o from CustomerOrder o
            where o.deliveryDate <= :lastDay
              and not exists (select c from OrderCancellation c where c.orderId = o.id)
              and not exists (select p from OrderPickup p where p.orderId = o.id)
            order by o.deliveryDate, o.placedAt""")
    List<Order> findUnsettledUpTo(@Param("lastDay") LocalDate lastDay);
}
