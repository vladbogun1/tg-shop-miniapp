package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.infra.SupplyRepository;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/** The timer of the cards the AI prepares for the new goods of the supplies. */
@Slf4j
@Component
public class SupplyCardJobs {

    private final SupplyRepository supplies;
    private final SupplyCardWork work;
    private final SupplyCardFilling filling;

    public SupplyCardJobs(SupplyRepository supplies, SupplyCardWork work, SupplyCardFilling filling) {
        this.supplies = supplies;
        this.work = work;
        this.filling = filling;
    }

    @SchedulerLock(name = "SupplyCardJobs.tick", lockAtMostFor = "PT5M", lockAtLeastFor = "PT1S")
    @Scheduled(fixedDelayString = "${app.supply.tick:PT3S}", initialDelayString = "${app.supply.first-tick:PT20S}")
    public void tick() {
        List<Long> busy = supplies.withBusyCards();
        for (Long id : busy) {
            try {
                work.advance(id);
                filling.fill(id);
            } catch (RuntimeException e) {
                log.warn("supply {}: step of the cards failed", id, e);
            }
        }
        if (!busy.isEmpty()) {
            filling.loadPhotosLater(busy);
        }
    }
}
