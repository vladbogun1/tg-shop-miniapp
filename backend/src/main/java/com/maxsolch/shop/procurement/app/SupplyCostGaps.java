package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.app.ExpenseBasis.Basis;
import com.maxsolch.shop.procurement.app.SupplyCostPlan.Spent;
import com.maxsolch.shop.procurement.domain.CostSheet;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyCostGap;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.infra.SupplyBoxRepository;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Everything that keeps the cost of a supply from being final. */
@Component
class SupplyCostGaps {

    private final SupplyBoxRepository boxes;
    private final SupplyJson json;

    SupplyCostGaps(SupplyBoxRepository boxes, SupplyJson json) {
        this.boxes = boxes;
        this.json = json;
    }

    Set<SupplyCostGap> of(Supply s, Basis b, List<Spent> spent, CostSheet sheet) {
        Set<SupplyCostGap> gaps = EnumSet.noneOf(SupplyCostGap.class);
        add(gaps, SupplyCostGap.GOODS_COMING, s.getPhase() != Supply.Phase.RECEIVED);
        List<SupplyBox> own = boxes.findBySupplyIdOrderByBoxNo(s.getId());
        add(gaps, SupplyCostGap.BOX_OPEN, own.stream().anyMatch(x -> x.getState() == SupplyBox.State.COUNTING));
        add(gaps, SupplyCostGap.THINGS_ASIDE, own.stream().anyMatch(x -> x.getState() == SupplyBox.State.POSTED
                && json.read(x.getDiscrepancies(), Discrepancies.class).open() > 0));
        boolean bill = spent.stream().anyMatch(Spent::bill);
        switch (s.getFreightState()) {
            case UNKNOWN -> gaps.add(SupplyCostGap.FREIGHT_UNKNOWN);
            case WAITING -> gaps.add(SupplyCostGap.FREIGHT_WAITING);
            case INVOICED -> add(gaps, SupplyCostGap.BILL_MISSING, !bill);
            case INCLUDED, FREE -> add(gaps, SupplyCostGap.BILL_UNEXPECTED, bill);
        }
        add(gaps, SupplyCostGap.NO_RATE, spent.stream().anyMatch(x -> x.expense() == null));
        add(gaps, SupplyCostGap.NO_PRICE, b.goods().stream().anyMatch(g -> !g.priced()));
        add(gaps, SupplyCostGap.NOT_SPREAD, sheet.leftMinor() != 0);
        return gaps;
    }

    private static void add(Set<SupplyCostGap> gaps, SupplyCostGap g, boolean there) {
        if (there) {
            gaps.add(g);
        }
    }
}
