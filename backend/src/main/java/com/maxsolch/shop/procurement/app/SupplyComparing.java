package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyComparison;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyDifference;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Line;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Shows what taking the newer reading of some pictures would change, before a person decides. Nothing is written. */
@Service
public class SupplyComparing {

    private final SupplyRepository supplies;
    private final SupplyDocumentRepository documents;
    private final SupplyReading reading;
    private final SupplyReview review;
    private final SupplyAccess access;
    private final SupplyJson json;

    public SupplyComparing(SupplyRepository supplies, SupplyDocumentRepository documents, SupplyReading reading, SupplyReview review, SupplyAccess access,
                           SupplyJson json) {
        this.supplies = supplies;
        this.documents = documents;
        this.reading = reading;
        this.review = review;
        this.access = access;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public SupplyComparison compare(long id, long documentId) {
        Supply s = supplies.findById(id).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        boolean waits = documents.findById(documentId).filter(d -> d.getSupplyId() == id).map(reading::readings)
                .filter(r -> r.next() != null && r.next().ended()).isPresent();
        if (!waits) {
            throw new DomainException.NotFound(SupplyError.NOT_FOUND);
        }
        SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
        Map<String, Line> was = lines(review.with(s, d, null));
        Map<String, Line> becomes = lines(review.with(s, d, documentId));
        List<SupplyDifference> out = new ArrayList<>();
        was.forEach((key, l) -> differ(l, becomes.get(key), out));
        becomes.forEach((key, l) -> {
            if (!was.containsKey(key)) {
                differ(null, l, out);
            }
        });
        return new SupplyComparison(out);
    }

    private static Map<String, Line> lines(ReviewResult r) {
        Map<String, Line> out = new LinkedHashMap<>();
        r.documents().forEach(d -> d.lines().forEach(l -> out.put(l.key(), l)));
        return out;
    }

    private void differ(Line was, Line becomes, List<SupplyDifference> out) {
        Line shown = was == null ? becomes : was;
        if (was == null || becomes == null) {
            out.add(new SupplyDifference(shown.title(), shown.variant(), Field.STATE, was == null ? null : text(was.qty()), becomes == null ? null : text(becomes.qty())));
            return;
        }
        add(shown, Field.MODEL, was.title(), becomes.title(), out);
        add(shown, Field.MARKING, was.variant(), becomes.variant(), out);
        add(shown, Field.QTY, text(was.qty()), text(becomes.qty()), out);
        if (access.finance()) {
            add(shown, Field.UNIT, SupplyFields.money(was.unitMinor()), SupplyFields.money(becomes.unitMinor()), out);
        }
    }

    private static void add(Line l, Field f, String was, String becomes, List<SupplyDifference> out) {
        if (!Objects.equals(was, becomes)) {
            out.add(new SupplyDifference(l.title(), l.variant(), f, was, becomes));
        }
    }

    /** Unknown is not zero and not «no line». */
    private static String text(Integer n) {
        return n == null ? "?" : n.toString();
    }
}
