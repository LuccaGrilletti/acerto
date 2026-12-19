package br.com.acerto.order;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface OrderDiscountRepository extends JpaRepository<OrderDiscount, UUID> {

    List<OrderDiscount> findByOrderIdOrderByGrantedAt(UUID orderId);

    List<OrderDiscount> findByOrderIdInOrderByGrantedAt(Collection<UUID> orderIds);
}
