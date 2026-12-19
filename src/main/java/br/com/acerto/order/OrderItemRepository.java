package br.com.acerto.order;

import br.com.acerto.menu.MealSize;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface OrderItemRepository extends JpaRepository<OrderItem, UUID> {

    /** Meals already ordered per offering and size. Remaining stock is derived, never stored. */
    @Query("""
            select i.offering.id as offeringId, i.size as size, sum(i.quantity) as quantity
            from OrderItem i where i.offering.id in :offeringIds
            group by i.offering.id, i.size
            """)
    List<OrderedQuantity> sumOrderedByOffering(@Param("offeringIds") Collection<UUID> offeringIds);

    interface OrderedQuantity {
        UUID getOfferingId();

        MealSize getSize();

        Long getQuantity();
    }
}
