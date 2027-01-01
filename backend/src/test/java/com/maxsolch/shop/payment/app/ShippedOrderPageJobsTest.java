package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.order.app.ParcelGuard;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.order.domain.OrderStates;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.payment.domain.PaymentError;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.jobs.Workers;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The payment pages close only when the parcel has left and Nova Poshta collects the rest. */
class ShippedOrderPageJobsTest {

    private final SumChangeGuard pages = mock(SumChangeGuard.class);
    private final PaymentInvoiceRepository invoices = mock(PaymentInvoiceRepository.class);
    private final OrderLookup orders = mock(OrderLookup.class);
    private final Order order = new Order();
    private final ShippedOrderPageJobs shipped = new ShippedOrderPageJobs(pages, invoices, orders,
            new ParcelGuard(ids -> Map.of()), Clock.systemUTC(), inline());

    @BeforeEach
    void setUp() {
        OrderFixtures.set(order, "id", UuidUtil.randomBytes());
        when(orders.findWithItems(any())).thenReturn(Optional.of(order));
    }

    @ParameterizedTest
    @CsvSource({"SHIPPED,true,1", "SHIPPED,false,0", "APPROVED,true,0"})
    void closesThePagesOfAParcelWithTheRestOnDelivery(OrderStatus status, boolean onDelivery, int closed) {
        OrderStates.withStatus(order, status);
        OrderFixtures.set(order, "balanceOnDelivery", onDelivery);

        shipped.onStatus(new OrderEvents.StatusChanged(order.getId()));

        verify(pages, times(closed)).change(any(), any());
    }

    @Test
    void theBankDidNotAnswer_theJobClosesThePageLater() {
        OrderStates.withStatus(order, OrderStatus.SHIPPED);
        OrderFixtures.set(order, "balanceOnDelivery", true);
        PaymentInvoice page = mock(PaymentInvoice.class);
        when(page.getOrderId()).thenReturn(order.getId());
        when(invoices.findPayable(any())).thenReturn(List.of(page, page));
        when(pages.change(any(), any())).thenThrow(new DomainException.Conflict(PaymentError.INVOICE_NOT_CLOSED));

        shipped.onStatus(new OrderEvents.StatusChanged(order.getId()));
        shipped.run();

        verify(pages, times(2)).change(any(), any());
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
