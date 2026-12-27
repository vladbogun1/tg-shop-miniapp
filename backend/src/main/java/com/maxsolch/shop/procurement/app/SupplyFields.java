package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.LineBasis;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyEdit.Target;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Known;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Choice;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * The value of every field that may be edited, exactly as the edit of it would write it: the screen shows it, sends it back as
 * «what I saw», and the server compares. An empty string — nothing.
 */
@Component
class SupplyFields {

    private final SupplyJson json;

    SupplyFields(SupplyJson json) {
        this.json = json;
    }

    /** @param finance without it the fields that tell what we pay are left out */
    Map<SupplyEdit, String> of(Target target, boolean finance, java.util.function.Function<SupplyEdit, String> value) {
        Map<SupplyEdit, String> out = new EnumMap<>(SupplyEdit.class);
        for (SupplyEdit e : SupplyEdit.values()) {
            if (e.target() == target && e != SupplyEdit.RATE && (finance || !e.field().money())) {
                out.put(e, value.apply(e));
            }
        }
        return out;
    }

    static String supply(SupplyEdit e, Supply s, SupplyDetails d) {
        return switch (e) {
            case TITLE -> s.getTitle();
            case ON_HAND -> s.isOnHand() ? "YES" : "";
            case FREIGHT -> said(d, Facts.SUPPLY, Field.FREIGHT);
            case FREIGHT_DUE -> text(s.getFreightDue());
            default -> throw new IllegalArgumentException(e.name());
        };
    }

    static String rate(SupplyDetails d, String currency) {
        BigDecimal r = SupplyReview.rate(d, currency);
        return r == null ? "" : r.toPlainString();
    }

    static String upload(SupplyDetails d, long documentId) {
        return said(d, Facts.upload(documentId), Field.UPLOAD);
    }

    String document(SupplyEdit e, SupplyDocument x) {
        OrderEvidence v = json.read(x.getEvidence(), OrderEvidence.class);
        return switch (e) {
            case SUPPLIER -> text(x.getSupplierId());
            case SELLER -> text(v.seller());
            case ORDER_NO -> text(x.getOrderNo());
            case ORDERED_ON -> text(x.getOrderedOn());
            case CURRENCY -> text(x.getCurrency());
            case TOTAL -> money(v.totalMinor());
            default -> throw new IllegalArgumentException(e.name());
        };
    }

    static String line(SupplyEdit e, SupplyLine l, SupplyDetails d, LineBasis b) {
        return switch (e) {
            case STATE -> l.getState() == SupplyLine.State.SKIPPED ? "SKIP" : "";
            case MODEL -> text(l.getTitleOriginal());
            case MARKING -> text(l.getVariantOriginal());
            case QTY -> text(l.getQtyOrdered());
            case UNIT -> money(l.getUnitFxMinor());
            case PRODUCT -> l.getLink() == SupplyLine.Link.NEW ? l.product() == null ? Choice.NEW : l.product() + "/" + Choice.NEW : l.product() == null ? "" : Known.key(l.product(), l.variant());
            case VARIANT -> text(d.cards().groups().stream().flatMap(g -> g.lines().stream()).filter(m -> m.line().equals(l.getSourceKey()))
                    .map(ReviewResult.Member::variant).filter(Objects::nonNull).findFirst().orElse(null));
            // counts only while the readings are those it was said about
            case NAME, COLOR, PRODUCT_REASON, CARD -> {
                Fact f = d.said().said(l.getSourceKey(), e.field());
                yield f == null || f.basis() != null && !Objects.equals(f.basis(), b.basis().get(e.field())) ? "" : f.value();
            }
            default -> throw new IllegalArgumentException(e.name());
        };
    }

    static String money(Long minor) {
        return minor == null ? "" : BigDecimal.valueOf(minor, 2).toPlainString();
    }

    private static String said(SupplyDetails d, String scope, Field f) {
        Fact x = d.said().said(scope, f);
        return x == null ? "" : x.value();
    }

    private static String text(Object o) {
        return o == null ? "" : o.toString();
    }
}
