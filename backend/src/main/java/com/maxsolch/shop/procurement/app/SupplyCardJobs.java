package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.infra.SupplyRepository;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** The timer of the cards the AI prepares for the new goods of the supplies. */
@Slf4j
@Component
public class SupplyCardJobs {

    private final SupplyRepository supplies;
    private final SupplyCardWork work;

    public SupplyCardJobs(SupplyRepository supplies, SupplyCardWork work) {
        this.supplies = supplies;
        this.work = work;
    }

    @SchedulerLock(name = "SupplyCardJobs.tick", lockAtMostFor = "PT5M", lockAtLeastFor = "PT1S")
    @Scheduled(fixedDelayString = "${app.supply.tick:PT3S}", initialDelayString = "PT20S")
    public void tick() {
        for (Long id : supplies.withBusyCards()) {
            try {
                work.advance(id);
            } catch (RuntimeException e) {
                log.warn("supply {}: step of the cards failed", id, e);
            }
        }
    }
}
