package br.com.acerto.order;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface OrderCancellationRepository extends JpaRepository<OrderCancellation, UUID> {

    boolean existsByOrderId(UUID orderId);

    List<OrderCancellation> findByOrderIdIn(Collection<UUID> orderIds);
}
