package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.PutAsideRow.Settled;
import com.maxsolch.shop.procurement.app.ReceiptCalculation.Position;
import com.maxsolch.shop.procurement.domain.LineBasis;
import com.maxsolch.shop.procurement.domain.LineProof;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyDocument.OrderHead;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.PrintedLine.Sums;
import com.maxsolch.shop.procurement.domain.PrintedLine.Words;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Goods bought besides the order, or given for free: a line in a document of its own, so the order stays what the supplier wrote and
 * its sums still come out.
 */
@Component
class ExtraPurchase {

    private static final String UAH = "UAH";

    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final CurrentActor actor;
    private final SupplyJson json;

    ExtraPurchase(SupplyDocumentRepository documents, SupplyLineRepository lines, CurrentActor actor, SupplyJson json) {
        this.documents = documents;
        this.lines = lines;
        this.actor = actor;
        this.json = json;
    }

    SupplyLine add(Supply s, SupplyBox b, int decision, Settled what, Position p, int position, Instant now) {
        long unit = p.row().receipts().getFirst().unitMinor();
        long total = Math.multiplyExact(unit, (long) what.qty());
        SupplyDocument d = SupplyDocument.of(s.getId(), actor.userId(), SupplyDocument.State.REVIEW, null, now);
        d.reviewed(new OrderHead(s.getSupplierId(), null, null, true, null, UAH, BigDecimal.ONE, null, null, total, total, null),
                json.write(OrderEvidence.NONE), SupplyDocument.State.FIXED, now);
        SupplyLine l = SupplyLine.of(s.getId(), documents.save(d).getId(), "extra-" + b.getId() + "-" + decision, now);
        l.reviewed(position, SupplyLine.State.ACTIVE, new Words(p.product().getTitle(), null, p.variant() == null ? null : p.variant().getName(), null),
                new Sums(what.qty(), unit, total, 0, total, total), json.write(new LineBasis(1, null, null)),
                json.write(new LineProof(1, null, null, null, null)), now);
        l.means(SupplyLine.Link.CHOSEN, UuidUtil.toUuid(p.product().getId()), p.variant() == null ? null : UuidUtil.toUuid(p.variant().getId()));
        return lines.save(l);
    }

    /** The goods are off the shelf again: nothing of the purchase is left. */
    void drop(List<SupplyLine> bought, Instant now) {
        for (SupplyLine l : bought) {
            l.cancelled(now);
            documents.findById(l.getDocumentId()).ifPresent(d -> d.excluded(now));
        }
    }
}
