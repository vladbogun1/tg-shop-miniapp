package com.maxsolch.shop.notification.app;

import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** The timer behind the outbox: messages that had to wait, whose sending failed, or was cut short by a restart. */
@Slf4j
@Component
public class NotificationOutboxJobs {

    private final OutboxSender sender;

    public NotificationOutboxJobs(OutboxSender sender) {
        this.sender = sender;
    }

    @SchedulerLock(name = "NotificationOutboxJobs.tick", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1S")
    @Scheduled(fixedDelayString = "${app.notification.outbox-tick:PT5S}",
            initialDelayString = "${app.notification.outbox-first-tick:PT45S}")
    public void tick() {
        try {
            sender.tidy();
            sender.drain();
        } catch (RuntimeException e) {
            log.warn("Outbox job failed: {}", e.toString());
        }
    }
}
