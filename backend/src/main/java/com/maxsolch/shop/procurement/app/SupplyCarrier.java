package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyDocument.OrderHead;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Goods of one order go to another supply: a document of their own carries them, the order itself stays with the pictures. */
@Component
class SupplyCarrier {

    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final CurrentActor actor;
    private final SupplyJson json;

    SupplyCarrier(SupplyDocumentRepository documents, SupplyLineRepository lines, CurrentActor actor, SupplyJson json) {
        this.documents = documents;
        this.lines = lines;
        this.actor = actor;
        this.json = json;
    }

    /**
     * The line goes back to the supply it was bought with: to its place in the order, so that the charges of the order lie on it again.
     *
     * @return false — it has no place there, or the rate of one of the orders was corrected since
     */
    boolean home(SupplyLine line, Supply to, Instant now) {
        SupplyLine left = line.getParentId() == null ? null : lines.findById(line.getParentId()).orElseThrow();
        if (left == null || left.getSupplyId() != to.getId() || left.getState() != SupplyLine.State.SPLIT || lines.findByParentIdOrderById(left.getId()).stream()
                .anyMatch(l -> !l.getId().equals(line.getId()) && l.getState() != SupplyLine.State.CANCELLED)) {
            return false;
        }
        SupplyDocument order = documents.findById(left.getDocumentId()).orElseThrow();
        SupplyDocument here = documents.findById(line.getDocumentId()).orElseThrow();
        if (!order.live() || !Objects.equals(order.getCurrency(), here.getCurrency()) || !sameRate(order, here)) {
            return false;
        }
        String key = left.getSourceKey();
        left.madeRoom(line, now);
        lines.saveAndFlush(left);                       // the place in the order is free before the line takes it
        line.comesHome(left, to.getId(), order.getId(), key, now);
        lines.saveAndFlush(line);
        if (lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(here.getSupplyId()).stream()
                .noneMatch(l -> l.getDocumentId() == here.getId() && l.getState() != SupplyLine.State.CANCELLED)) {
            here.excluded(now);
            documents.save(here);
        }
        return true;
    }

    private static boolean sameRate(SupplyDocument a, SupplyDocument b) {
        return a.getFxRate() == null ? b.getFxRate() == null : b.getFxRate() != null && a.getFxRate().compareTo(b.getFxRate()) == 0;
    }

    /** @param goods all of the order {@code order}; @return the number of the document */
    long document(long order, Supply to, List<SupplyLine> goods, Instant now) {
        SupplyDocument of = documents.findById(order).orElseThrow();
        long gross = goods.stream().mapToLong(l -> l.getGrossFxMinor() == null ? 0 : l.getGrossFxMinor()).sum();
        long net = goods.stream().mapToLong(l -> l.getNetFxMinor() == null ? 0 : l.getNetFxMinor()).sum();
        SupplyDocument d = SupplyDocument.of(to.getId(), actor.userId(), SupplyDocument.State.REVIEW, null, now);
        d.reviewed(new OrderHead(of.getSupplierId(), null, null, true, of.getOrderedOn(), of.getCurrency(), of.getFxRate(), of.getRateOn(), of.getRateSource(),
                gross, net, null), json.write(OrderEvidence.NONE), SupplyDocument.State.FIXED, now);
        return documents.save(d).getId();
    }
}
