package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyShipment;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Where the goods are and when they come. Any admin says it, also about the rest of a supply that came in part; customers see the
 * term through the batch.
 */
@Service
public class SupplyDelivery {

    private final SupplyCommands commands;
    private final PreorderBatchRepository batches;
    private final SiteRevalidator site;
    private final SupplyJson json;
    private final Clock clock;

    public SupplyDelivery(SupplyCommands commands, PreorderBatchRepository batches, SiteRevalidator site, SupplyJson json, Clock clock) {
        this.commands = commands;
        this.batches = batches;
        this.site = site;
        this.json = json;
        this.clock = clock;
    }

    /** @param shipment the whole of it: what is not given is not known any more */
    public SupplyMutation set(long id, UUID key, Long version, Supply.Transport status, SupplyShipment shipment) {
        SupplyShipment given = shipment == null ? SupplyShipment.NONE : shipment;
        if (status == null || !given.fits()) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        SupplyShipment next = given.tidy();
        if (next == null) {
            throw new DomainException.BadRequest(SupplyError.BAD_ETA);
        }
        return commands.run(id, new Command(key, version, "TRANSPORT", List.of(status, next)), s -> {
            if (!s.getPhase().expected()) {
                throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
            }
            SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
            PreorderBatch b = batches.findForUpdate(s.getBatchId()).orElseThrow();
            SupplyReceiving.requireReceivable(s, b);
            if (status == s.getTransport() && next.equals(known(d, b))) {
                return Outcome.same();
            }
            s.goes(status);
            s.remembers(json.write(d.shipped(next)));
            batch(b, status, next);
            site.allChanged();
            return Outcome.of(SupplyChange.note(note(status, next)));
        });
    }

    /** A supply carried over from the old screen has its term only in the batch. */
    static SupplyShipment known(SupplyDetails d, PreorderBatch b) {
        SupplyShipment x = d.shipment();
        if (x != null || b == null) {
            return x == null ? SupplyShipment.NONE : x;
        }
        return new SupplyShipment(b.etaModeEnum(), b.getEtaFrom(), b.getEtaTo(), null, null, null);
    }

    private void batch(PreorderBatch b, Supply.Transport status, SupplyShipment x) {
        if (b.getStatus().open()) {                                     // after the first box the batch has arrived; the rest travels under the supply
            b.moveTo(PreorderBatch.Status.valueOf(status.name()));
            if (status != Supply.Transport.ORDERED && b.getInTransitAt() == null) {
                b.setInTransitAt(clock.instant());
            }
        }
        b.setEtaMode(x.eta().name());
        b.setEtaFrom(x.from());
        b.setEtaTo(x.to());
        batches.save(b);
    }

    private static String note(Supply.Transport status, SupplyShipment x) {
        return String.join(" · ", java.util.stream.Stream.of(status, x.from(), x.to(), x.carrier(), x.tracking(), x.way()).filter(Objects::nonNull)
                .map(Object::toString).toList());
    }
}
