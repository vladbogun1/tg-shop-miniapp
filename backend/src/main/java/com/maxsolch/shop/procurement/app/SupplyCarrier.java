package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyDocument.OrderHead;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/** Goods of one order go to another supply: a document of their own carries them, the order itself stays with the pictures. */
@Component
class SupplyCarrier {

    private final SupplyDocumentRepository documents;
    private final CurrentActor actor;
    private final SupplyJson json;

    SupplyCarrier(SupplyDocumentRepository documents, CurrentActor actor, SupplyJson json) {
        this.documents = documents;
        this.actor = actor;
        this.json = json;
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
