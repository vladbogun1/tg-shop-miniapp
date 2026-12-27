package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.jobs.Workers;
import com.maxsolch.shop.platform.tx.OnCommitted;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.NbuRates;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDetails.DayRate;
import com.maxsolch.shop.procurement.domain.SupplyEvents.RateNeeded;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * Takes the official rate for a supply after the commit that needed it: the bank is never asked under a lock. When the bank does
 * not answer the supply says «нужен курс»: a person types one, or the next change of the supply asks again.
 */
@Slf4j
@Component
class SupplyRates {

    private final NbuRates bank;
    private final SupplyCommands commands;
    private final SupplyReview review;
    private final SupplyJson json;
    private final ExecutorService worker;

    SupplyRates(NbuRates bank, SupplyCommands commands, SupplyReview review, SupplyJson json, Workers workers) {
        this.bank = bank;
        this.commands = commands;
        this.review = review;
        this.json = json;
        this.worker = workers.single("supply-rates");
    }

    @OnCommitted
    void onNeeded(RateNeeded e) {
        worker.execute(() -> {
            try {
                take(e);
            } catch (RuntimeException ex) {
                log.warn("supply {}: no rate of {} for {}: {}", e.supplyId(), e.currency(), e.on(), ex.toString());
            }
        });
    }

    void take(RateNeeded e) {
        BigDecimal rate = bank.rate(e.currency(), e.on());
        commands.system(e.supplyId(), "rate:" + e.supplyId() + ":" + e.version() + ":" + e.currency() + ":" + e.on(), "RATE", s -> {
            SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
            DayRate now = new DayRate(rate, e.on());
            if (!s.getPhase().draft() || now.equals(d.rates().get(e.currency()))) {
                return new Outcome(null, null, List.of());
            }
            review.run(s, d.rate(e.currency(), now));
            return Outcome.of(SupplyChange.note(e.currency() + " " + rate.toPlainString() + " " + e.on()));
        });
    }
}
