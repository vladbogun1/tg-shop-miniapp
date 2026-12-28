package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.stream.Collectors;

/** May the lines of a fixed order be laid out differently: only while nothing stands on them. */
@Component
class SupplyRegrouping {

    private final SupplyGivingUp boxes;
    private final ReceiptExpenses expenses;
    private final SupplyJson json;

    SupplyRegrouping(SupplyGivingUp boxes, ReceiptExpenses expenses, SupplyJson json) {
        this.boxes = boxes;
        this.expenses = expenses;
        this.json = json;
    }

    void requireFree(Supply s, Collection<SupplyLine> lines) {
        requireOpen(s);
        if (lines.stream().anyMatch(SupplyLine::touched)) {
            throw new DomainException.Conflict(SupplyError.ALREADY_RECEIVED);
        }
        if (lines.stream().anyMatch(l -> l.getState() != SupplyLine.State.ACTIVE)
                || expenses.paidFor(s.getBatchId(), lines.stream().map(SupplyLine::getId).collect(Collectors.toSet()))) {
            throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
        }
    }

    /** Something is still expected and nobody counts it now. The lines of a supply of the old screen are also its plan until the first box. */
    void requireOpen(Supply s) {
        if (!s.getPhase().expected()) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
        boxes.requireNoOpenBox(s.getId());
        if (s.getPhase() == Supply.Phase.FIXED && Boolean.TRUE.equals(json.read(s.getDetails(), SupplyDetails.class).legacy())) {
            throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
        }
    }
}
