package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.order.app.ParcelGuard;
import com.maxsolch.shop.order.domain.OrderEvents;
import com.maxsolch.shop.payment.domain.PaymentInvoice;
import com.maxsolch.shop.payment.infra.PaymentInvoiceRepository;
import com.maxsolch.shop.platform.jobs.Workers;
import com.maxsolch.shop.platform.tx.OnCommitted;
import com.maxsolch.shop.platform.util.UuidUtil;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;

/**
 * A parcel that left with наложка for the rest must not be paid online as well: its payment pages are closed the
 * moment the order ships, whoever moved it (an admin or Nova Poshta's tracking), also a page with a declined card,
 * which takes another one. The bank did not answer, or NP has the parcel while the order is not SHIPPED yet — the job
 * closes them a little later. New pages are refused by {@link OnlinePaymentService}.
 */
@Slf4j
@Component
class ShippedOrderPageJobs {

    private final SumChangeGuard pages;
    private final PaymentInvoiceRepository invoices;
    private final OrderLookup orders;
    private final ParcelGuard parcels;
    private final Clock clock;
    private final ExecutorService worker;

    ShippedOrderPageJobs(SumChangeGuard pages, PaymentInvoiceRepository invoices, OrderLookup orders, ParcelGuard parcels,
                      Clock clock, Workers workers) {
        this.pages = pages;
        this.invoices = invoices;
        this.orders = orders;
        this.parcels = parcels;
        this.clock = clock;
        this.worker = workers.single("shipped-order-pages");
    }

    @OnCommitted
    public void onStatus(OrderEvents.StatusChanged e) {
        worker.execute(() -> closeIfCollected(e.orderId()));
    }

    @Scheduled(fixedDelayString = "${app.payment.shipped-pages-ms:120000}", initialDelay = 100_000)
    @SchedulerLock(name = "ShippedOrderPageJobs.run", lockAtMostFor = "PT15M", lockAtLeastFor = "PT5S")
    public void run() {
        Map<String, byte[]> withPage = new TreeMap<>();
        for (PaymentInvoice i : invoices.findPayable(clock.instant().minus(SumChangeGuard.BANK_LAG))) {
            withPage.put(UuidUtil.toString(i.getOrderId()), i.getOrderId());
        }
        withPage.values().forEach(this::closeIfCollected);
    }

    private void closeIfCollected(byte[] orderId) {
        try {
            if (orders.findWithItems(orderId).filter(parcels::collectsTheRest).isPresent()) {
                pages.change(orderId, () -> null);
            }
        } catch (RuntimeException ex) {
            log.warn("Payment pages of shipped order {} are not closed yet: {}", UuidUtil.toString(orderId),
                    ex.toString());
        }
    }
}
