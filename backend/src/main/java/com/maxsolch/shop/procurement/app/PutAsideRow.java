package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyResolution;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.receiving.BoxCounts;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.Action;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.Item;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies.Left;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Count;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Expected;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Receipt;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.Row;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * What a person decided about a thing that was put aside, checked and turned into what comes on the shelf. Nothing is guessed: whose
 * unit it is and what was paid for it have to be said.
 */
@Component
class PutAsideRow {

    private static final int UNITS_MAX = 9_999;
    private static final int NOTE_MAX = 500;
    private static final long MONEY_MAX = 10_000_000_000L;
    /** Stands for the line that is made only when the decision is carried out. */
    private static final long NEW_LINE = 0;

    /** @param row null — nothing goes on the shelf */
    record Settled(Item item, Action action, int qty, int damaged, Row row, String note) {
    }

    private final ReceiptCalculation calculation;
    private final BoxGoods goods;
    private final SupplyAccess access;

    PutAsideRow(ReceiptCalculation calculation, BoxGoods goods, SupplyAccess access) {
        this.calculation = calculation;
        this.goods = goods;
        this.access = access;
    }

    Settled of(SupplyResolution r, Discrepancies all, List<SupplyLine> own) {
        Item i = all.item(r.item()).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        if (r.action() == null) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        int damaged = r.damaged() == null ? 0 : r.damaged();
        String note = r.note() == null || r.note().isBlank() ? null : r.note().strip();
        if (note != null && note.length() > NOTE_MAX) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        requireUnits(r, damaged, i, all);
        Row row = !r.action().shelves() ? null : switch (r.action()) {
            case ORDERED -> ordered(r, damaged, i, own);
            case REPLACEMENT -> replacement(r, i, own, note);
            default -> bought(r, i, note);
        };
        return new Settled(i, r.action(), r.qty(), damaged, row, note);
    }

    private static void requireUnits(SupplyResolution r, int damaged, Item i, Discrepancies all) {
        boolean counting = r.action() == Action.COUNTED;
        if (counting && all.counted(i)) {
            throw new DomainException.Conflict(SupplyError.ALREADY_RESOLVED);
        }
        if (!counting && !all.counted(i)) {
            throw new DomainException.Conflict(SupplyError.COUNT_INCOMPLETE).withDetails(Map.of("goods", List.of(i.goods())));
        }
        if (r.qty() < (counting ? 0 : 1) || r.qty() > UNITS_MAX || damaged < 0 || damaged > r.qty()) {
            throw new DomainException.BadRequest(SupplyError.BAD_QUANTITY);
        }
        if (counting) {
            return;
        }
        Left left = all.left(i);
        if (left.all() == 0) {
            throw new DomainException.Conflict(SupplyError.ALREADY_RESOLVED);
        }
        boolean wholeOnly = r.action().shelves() && r.action() != Action.ORDERED;
        if (r.qty() - damaged > left.whole() || damaged > left.damaged() || wholeOnly && damaged > 0) {
            throw new DomainException.BadRequest(SupplyError.BAD_QUANTITY);
        }
    }

    /** The card is said only for a thing the box did not know. */
    private String cardOf(SupplyResolution r, Item i) {
        if (!BoxCounts.unknown(i.goods())) {
            return i.goods();
        }
        if (r.goods() == null || BoxCounts.unknown(r.goods())) {
            throw new DomainException.BadRequest(SupplyError.PRODUCT_GONE);
        }
        goods.requireSold(r.goods());
        return r.goods();
    }

    private Row ordered(SupplyResolution r, int damaged, Item i, List<SupplyLine> own) {
        String card = cardOf(r, i);
        List<Expected> expected = calculation.expected(own).stream().filter(e -> e.goods().equals(card)).toList();
        Row row = ReceiptPlan.of(expected, List.of(new Count(card, r.qty(), r.qty(), damaged, Map.of())), true).rows().getFirst();
        if (row.extra() + row.extraDamaged() > 0) {
            throw new DomainException.Conflict(SupplyError.NO_EXPECTED_LINES);
        }
        return row;
    }

    private Row replacement(SupplyResolution r, Item i, List<SupplyLine> own, String note) {
        String card = cardOf(r, i);
        SupplyLine line = own.stream().filter(l -> l.getId().equals(r.lineId())).findFirst()
                .orElseThrow(() -> new DomainException.BadRequest(SupplyError.SOURCE_MISSING));
        long extra = r.extraMinor() == null ? 0 : r.extraMinor();
        if (BoxGoods.key(line).equals(card) || extra < 0 || extra > MONEY_MAX) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        if (line.waiting() < r.qty()) {
            throw new DomainException.Conflict(SupplyError.NO_EXPECTED_LINES);
        }
        if (extra > 0) {
            access.requireFinance();
            requireNote(note);
        }
        Expected e = calculation.expected(own).stream().filter(x -> x.lineId() == line.getId()).findFirst().orElseThrow();
        return shelved(card, r.qty(), ReceiptPlan.instead(e, r.qty(), extra));
    }

    private Row bought(SupplyResolution r, Item i, String note) {
        access.requireFinance();
        requireNote(note);
        boolean free = r.action() == Action.SAMPLE;
        if (!free && (r.unitMinor() == null || r.unitMinor() < 1 || r.unitMinor() > MONEY_MAX)) {
            throw new DomainException.BadRequest(SupplyError.SOURCE_MISSING);
        }
        return shelved(cardOf(r, i), r.qty(), List.of(new Receipt(NEW_LINE, 1, r.qty(), free ? 0 : r.unitMinor(), false)));
    }

    private static void requireNote(String note) {
        if (note == null) {
            throw new DomainException.BadRequest(SupplyError.REASON_REQUIRED);
        }
    }

    private static Row shelved(String card, int qty, List<Receipt> receipts) {
        return new Row(card, State.READY, qty, receipts, 0, 0, 0);
    }
}
