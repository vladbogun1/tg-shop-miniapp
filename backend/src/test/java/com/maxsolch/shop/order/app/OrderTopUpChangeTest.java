package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.DeliveryMethod;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderError;
import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** «За счёт магазина» writes off the whole rest, so it is offered only when the whole rest is asked online. */
class OrderTopUpChangeTest {

    private final OrderOps ops = mock(OrderOps.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final DomainEvents events = mock(DomainEvents.class);
    private final OrderTopUpChange change = new OrderTopUpChange(ops, orders, events, mock(ParcelGuard.class));
    private final Order order = new Order();

    @BeforeEach
    void prepaidOrderAskedForMore() {
        OrderFixtures.set(order, "id", UuidUtil.randomBytes());
        OrderFixtures.set(order, "status", OrderStatus.APPROVED);
        OrderFixtures.set(order, "deliveryMethod", DeliveryMethod.NOVA_POSHTA);
        OrderFixtures.set(order, "subtotalMinor", 100_000L);
        OrderFixtures.set(order, "totalMinor", 100_000L);
        OrderFixtures.set(order, "receivedMinor", 10_000L);
        OrderFixtures.set(order, "paid", true);
        OrderFixtures.set(order, "paymentDueAt", Instant.parse("2027-01-02T12:00:00Z"));
        when(ops.lock(any())).thenReturn(order);
        when(orders.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void waive_refusedWhenPartOfTheRestIsCollectedOnDelivery() {
        OrderFixtures.set(order, "prepaymentMinor", 40_000L);

        assertThatThrownBy(() -> change.apply(order.getId(), OrderTopUp.Mode.WAIVE))
                .isInstanceOfSatisfying(DomainException.BadRequest.class,
                        e -> assertThat(e.errorCode()).isEqualTo(OrderError.TOPUP_WAIVE_SPLIT));
        assertThat(order.getTotalMinor()).isEqualTo(100_000);
        verifyNoInteractions(events);
    }

    @Test
    void waive_writesOffTheRestOfAFullOnlineOrder() {
        OrderFixtures.set(order, "prepaymentMinor", 0L);

        change.apply(order.getId(), OrderTopUp.Mode.WAIVE);

        assertThat(order.getTotalMinor()).isEqualTo(10_000);
    }
}
