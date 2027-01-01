package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.order.domain.OrderStates;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.platform.jobs.Workers;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Optional;
import java.util.concurrent.ExecutorService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The payment page closes only when the parcel has left and Nova Poshta collects the rest. */
class ShippedOrderPagesTest {

    @ParameterizedTest
    @CsvSource({"SHIPPED,true,1", "SHIPPED,false,0", "APPROVED,true,0"})
    void closesThePageOfAParcelWithTheRestOnDelivery(OrderStatus status, boolean onDelivery, int closed) {
        Order order = new Order();
        OrderFixtures.set(order, "id", UuidUtil.randomBytes());
        OrderStates.withStatus(order, status);
        OrderFixtures.set(order, "balanceOnDelivery", onDelivery);
        OnlinePaymentService payments = mock(OnlinePaymentService.class);
        OrderLookup orders = mock(OrderLookup.class);
        when(orders.findWithItems(order.getId())).thenReturn(Optional.of(order));

        new ShippedOrderPages(payments, orders, inline()).onStatus(new OrderEvents.StatusChanged(order.getId()));

        verify(payments, times(closed)).closeOpenInvoices(order.getId());
    }

    private static Workers inline() {
        ExecutorService now = mock(ExecutorService.class);
        doAnswer(inv -> {
            inv.<Runnable>getArgument(0).run();
            return null;
        }).when(now).execute(any());
        Workers workers = mock(Workers.class);
        when(workers.single(any())).thenReturn(now);
        return workers;
    }
}
