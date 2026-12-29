package com.maxsolch.shop.order.infra;

import com.maxsolch.shop.order.domain.OrderGuest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OrderGuestRepository extends JpaRepository<OrderGuest, byte[]> {

    Optional<OrderGuest> findByIdemKeyHash(byte[] idemKeyHash);

    List<OrderGuest> findByEmail(String email);
}
