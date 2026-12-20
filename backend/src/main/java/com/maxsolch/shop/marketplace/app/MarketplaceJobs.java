package com.maxsolch.shop.marketplace.app;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Background schedule of the marketplace sync: one node at a time. The work itself is {@link ShadowOrderPoll}. */
@Component
public class MarketplaceJobs {

    private final ShadowOrderPoll poll;

    public MarketplaceJobs(ShadowOrderPoll poll) {
        this.poll = poll;
    }

    @SchedulerLock(name = "MarketplaceJobs.pollOrders", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    @Scheduled(cron = "${app.marketplace.rozetka.poll-cron:0 */2 * * * *}")
    public void pollOrders() {
        poll.pollAll();
    }
}
