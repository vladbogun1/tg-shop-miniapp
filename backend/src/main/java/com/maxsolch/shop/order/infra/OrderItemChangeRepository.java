package com.maxsolch.shop.order.infra;

import com.maxsolch.shop.order.domain.OrderItemChange;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface OrderItemChangeRepository extends JpaRepository<OrderItemChange, Long> {

    List<OrderItemChange> findByOrderIdOrderByIdAsc(byte[] orderId);

    List<OrderItemChange> findByOrderIdInOrderByIdAsc(Collection<byte[]> orderIds);
}
