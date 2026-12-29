package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProductShelf;
import com.maxsolch.shop.catalog.app.ProductShelf.OnShelf;
import com.maxsolch.shop.catalog.domain.ShelfPlan;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyBoxHead;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.SupplyStep;
import com.maxsolch.shop.procurement.domain.SupplyStep.Bill;
import com.maxsolch.shop.procurement.domain.SupplyStep.Goods;
import com.maxsolch.shop.procurement.infra.BatchExpenseRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** What to do with a supply next, for the one who looks: the bill is named only to those who see the money. */
@Component
class SupplyNext {

    /** The bill of the delivery is asked about a week after the order when no day was named. */
    private static final int BILL_DAYS = 7;

    private final BatchExpenseRepository expenses;
    private final ProductShelf shelf;
    private final ShopZone zone;
    private final Clock clock;

    SupplyNext(BatchExpenseRepository expenses, ProductShelf shelf, ShopZone zone, Clock clock) {
        this.expenses = expenses;
        this.shelf = shelf;
        this.zone = zone;
        this.clock = clock;
    }

    SupplyStep of(Supply s, SupplyDetails d, PreorderBatch b, List<SupplyBoxHead> boxes, List<SupplyLine> own, boolean finance) {
        if (s.getPhase().draft()) {
            return SupplyStep.ofDraft(s.getPhase(), d.blockers());
        }
        List<OnShelf> hidden = s.getPhase() == Supply.Phase.RECEIVED && !Boolean.TRUE.equals(d.legacy()) ? hidden(own) : List.of();
        return SupplyStep.ofFixed(new Goods(s.getPhase(), boxes.stream().anyMatch(x -> x.state() == SupplyBox.State.COUNTING),
                boxes.stream().mapToInt(SupplyBoxHead::putAside).sum(), finance && b != null ? bill(s, d, b) : Bill.NONE,
                hidden.stream().anyMatch(c -> !c.missing().isEmpty()), !hidden.isEmpty()));
    }

    /** Goods that came and that customers do not see, though nobody has decided so. */
    private List<OnShelf> hidden(List<SupplyLine> own) {
        Set<UUID> came = own.stream().filter(l -> l.getQtyReceived() > 0).map(SupplyLine::product).filter(Objects::nonNull).collect(Collectors.toSet());
        return came.isEmpty() ? List.of() : shelf.look(came, false).stream().filter(c -> !c.active() && !c.archived() && c.stock() > 0
                && (c.plan() == null || c.plan().getState() != ShelfPlan.State.KEEP_HIDDEN)).toList();
    }

    private Bill bill(Supply s, SupplyDetails d, PreorderBatch b) {
        LocalDate day = billOn(s, d, b, !expenses.billed(Set.of(b.getId())).isEmpty());
        return day == null ? Bill.NONE : day.isAfter(LocalDate.ofInstant(clock.instant(), zone.zone())) ? Bill.LATER : Bill.DUE;
    }

    /**
     * The day to ask for the bill; null — none is waited for. It is the day somebody named, or a week after the order; the goods are
     * here — at once. What was never said about an order of the old screen is not asked about.
     */
    LocalDate billOn(Supply s, SupplyDetails d, PreorderBatch b, boolean billed) {
        boolean asked = switch (s.getFreightState()) {
            case WAITING -> true;
            case UNKNOWN -> !Boolean.TRUE.equals(d.legacy()) && b.getArrivedAt() != null;
            case INVOICED -> !Boolean.TRUE.equals(d.legacy()) && !billed;
            case INCLUDED, FREE -> false;
        };
        if (!asked || s.isFreightClosed()) {
            return null;
        }
        if (s.getFreightState() != Supply.Freight.WAITING && b.getArrivedAt() != null) {
            return LocalDate.ofInstant(b.getArrivedAt(), zone.zone());
        }
        return s.getFreightDue() != null ? s.getFreightDue() : LocalDate.ofInstant(s.getCreatedAt(), zone.zone()).plusDays(BILL_DAYS);
    }
}
