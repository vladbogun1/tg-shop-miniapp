package com.maxsolch.shop.order.app;

import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** During a release the previous version still places orders for a couple of minutes, without a seller. */
@Slf4j
@Component
public class OrderSellerJobs {

    private final OrderSellers orders;

    OrderSellerJobs(OrderSellers orders) {
        this.orders = orders;
    }

    @SchedulerLock(name = "OrderSellerJobs.assign", lockAtMostFor = "PT5M", lockAtLeastFor = "PT5S")
    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT3M")
    public void assign() {
        int n = orders.assignSellerless();
        if (n > 0) {
            log.info("{} orders of the previous version assigned to the main seller", n);
        }
    }
}
