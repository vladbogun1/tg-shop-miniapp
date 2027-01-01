package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.platform.jobs.Workers;
import com.maxsolch.shop.platform.tx.OnCommitted;
import com.maxsolch.shop.platform.util.UuidUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;

/**
 * A parcel that left with наложка for the rest must not be paid online as well: its open payment page is closed the
 * moment the order ships, whoever moved it (an admin or Nova Poshta's tracking). New pages are refused by
 * {@link OnlinePaymentService}.
 */
@Slf4j
@Component
class ShippedOrderPages {

    private final OnlinePaymentService payments;
    private final OrderLookup orders;
    private final ExecutorService worker;

    ShippedOrderPages(OnlinePaymentService payments, OrderLookup orders, Workers workers) {
        this.payments = payments;
        this.orders = orders;
        this.worker = workers.single("shipped-order-pages");
    }

    @OnCommitted
    public void onStatus(OrderEvents.StatusChanged e) {
        worker.execute(() -> {
            try {
                orders.findWithItems(e.orderId())
                        .filter(o -> o.getStatus() == OrderStatus.SHIPPED && o.isBalanceOnDelivery())
                        .ifPresent(o -> payments.closeOpenInvoices(o.getId()));
            } catch (RuntimeException ex) {
                log.warn("Payment pages of shipped order {} are not closed: {}", UuidUtil.toString(e.orderId()),
                        ex.toString());
            }
        });
    }
}
