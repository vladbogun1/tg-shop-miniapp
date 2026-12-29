package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.CorrectionImpact.Seen;
import com.maxsolch.shop.procurement.app.CorrectionStep.Righted;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Joint;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionPreview;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCorrected;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyBatchStore;
import com.maxsolch.shop.procurement.infra.SupplyEventStore.Marks;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * «Строка из другой поставки»: goods that have come were written down in the wrong supply. The line goes to the right one with its
 * purchase and everything that is left or sold of it; the shelf, the lots, their dates and their turn stay as they are. The expenses of
 * both supplies are shared anew.
 */
@Service
public class SupplyReassigning {

    private record Done(Righted what, SupplyCorrectionPreview seen, String state, int units) {
    }

    private final SupplyCommands commands;
    private final SupplyAccess access;
    private final SupplyRegrouping regrouping;
    private final SupplyGivingUp boxes;
    private final SupplyBoxes goods;
    private final SupplyCarrier carrier;
    private final PreorderBatchRepository batches;
    private final PreorderBatchItemRepository items;
    private final SupplyLineRepository lines;
    private final SupplyBatchStore store;
    private final PurchasePrices prices;
    private final ReceiptExpenses expenses;
    private final CorrectionImpact impact;
    private final SupplyProjection projection;
    private final ReceiptTokens tokens;
    private final SupplyJson json;
    private final Clock clock;

    SupplyReassigning(SupplyCommands commands, SupplyAccess access, SupplyRegrouping regrouping, SupplyGivingUp boxes, SupplyBoxes goods, SupplyCarrier carrier,
                      PreorderBatchRepository batches, PreorderBatchItemRepository items, SupplyLineRepository lines, SupplyBatchStore store,
                      PurchasePrices prices, ReceiptExpenses expenses, CorrectionImpact impact, SupplyProjection projection, ReceiptTokens tokens,
                      SupplyJson json, Clock clock) {
        this.commands = commands;
        this.access = access;
        this.regrouping = regrouping;
        this.boxes = boxes;
        this.goods = goods;
        this.carrier = carrier;
        this.batches = batches;
        this.items = items;
        this.lines = lines;
        this.store = store;
        this.prices = prices;
        this.expenses = expenses;
        this.impact = impact;
        this.projection = projection;
        this.tokens = tokens;
        this.json = json;
        this.clock = clock;
    }

    /** @param target the supply the line was bought with */
    public SupplyCorrectionPreview preview(long id, long line, Long target) {
        requireAsked(id, target);
        return shown(commands.rehearse(Set.of(id, target), all -> move(all.get(id), all.get(target), line)));
    }

    public SupplyRegrouped apply(long id, UUID key, Long version, long line, Long target, Long targetVersion, String token, String reason) {
        requireAsked(id, target);
        String why = SupplyReason.required(reason);
        Map<Long, Long> other = new HashMap<>();
        other.put(target, targetVersion);
        return commands.together(id, new Command(key, version, "CORRECTION", Arrays.asList("SUPPLY", line, token, why)), other, all -> {
            Supply to = all.get(target);
            Done d = move(all.get(id), to, line);
            if (!tokens.good(token, d.state())) {
                throw new DomainException.Conflict(SupplyError.PREVIEW_CHANGED).withDetails(Map.of("preview", shown(d)));
            }
            Outcome told = Outcome.of(SupplyChange.corrected(told(d))).because(why).marked(new Marks(line, null, null, null));
            return new Joint(told.warning(d.what().warnings().toArray(String[]::new)), Map.of(to, told));
        });
    }

    private void requireAsked(long id, Long target) {
        access.requireFinance();
        if (target == null || target == id) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
    }

    private Done move(Supply from, Supply to, long lineId) {
        requireReceived(from);
        requireReceived(to);
        Map<Long, PreorderBatch> locked = new HashMap<>();
        Stream.of(from.getBatchId(), to.getBatchId()).sorted().forEach(b -> locked.put(b, batches.findForUpdate(b).orElseThrow()));
        PreorderBatch a = locked.get(from.getBatchId());
        PreorderBatch b = locked.get(to.getBatchId());
        SupplyReceiving.requireReceivable(from, a);
        SupplyReceiving.requireReceivable(to, b);
        List<SupplyLine> own = goods.own(from.getId());
        List<SupplyLine> there = goods.own(to.getId());
        SupplyLine line = own.stream().filter(l -> l.getId() == lineId).findFirst().orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        if (own.size() == 1) {
            throw new DomainException.Conflict(SupplyError.NOTHING_LEFT);
        }
        long revisions = from.getCostRev() + to.getCostRev();
        Instant now = clock.instant();
        Seen before = impact.now(from, own).and(impact.now(to, there));

        List<PreorderBatchItem> came = received(a, own, b, there, line, now);
        rebind(line, to, came, now);
        List<SupplyLine> left = settled(from);
        List<SupplyLine> joined = settled(to);
        lines.flush();                                  // the sales are counted by plain SQL

        Righted what = new Righted(SupplyCorrections.name(line), lineId, String.valueOf(from.getId()), String.valueOf(to.getId()), warnings(from, to, line));
        SupplyCorrectionPreview seen = impact.between(before, impact.now(from, left).and(impact.now(to, joined)), what, clock.instant().plus(ReceiptTokens.LIFE));
        String state = "reassign|" + from.getId() + "|" + to.getId() + "|" + lineId + "|" + revisions + "|" + json.write(Arrays.asList(seen.rows(), seen.warnings()));
        return new Done(what, seen, state, came.stream().mapToInt(PreorderBatchItem::getQtyArrived).sum());
    }

    /** What has come of the line, in money both supplies count in. */
    private List<PreorderBatchItem> received(PreorderBatch a, List<SupplyLine> own, PreorderBatch b, List<SupplyLine> there, SupplyLine line, Instant now) {
        expenses.spread(a.getId(), own);                // an expense of the old screen may be named for a receipt: now it is named for its line
        expenses.spread(b.getId(), there);
        if (expenses.paidFor(a.getId(), Set.of(line.getId()))) {
            throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
        }
        boolean same = a.getCurrency().equals(b.getCurrency()) && ("UAH".equals(a.getCurrency()) || a.getFxRate() != null && b.getFxRate() != null
                && a.getFxRate().compareTo(b.getFxRate()) == 0);
        if (!same) {
            prices.inHryvnias(a, own, now);
            prices.inHryvnias(b, there, now);
        }
        List<PreorderBatchItem> came = prices.of(List.of(line.getId()));
        if (came.isEmpty()) {                           // nothing of it has come: it is transferred, not corrected
            throw new DomainException.Conflict(SupplyError.NOT_RECEIVED);
        }
        return came;
    }

    private void rebind(SupplyLine line, Supply to, List<PreorderBatchItem> came, Instant now) {
        if (!carrier.home(line, to, now)) {
            long document = carrier.document(line.getDocumentId(), to, List.of(line), now);
            SupplyLine left = line.goesTo(to.getId(), document, now);
            lines.saveAndFlush(line);                   // the place in the order is free before another row takes it
            line.cameFrom(lines.save(left));
            lines.save(line);
        }
        came.forEach(i -> i.setBatchId(to.getBatchId()));
        items.saveAll(came);
        items.flush();
    }

    private List<SupplyLine> settled(Supply s) {
        regrouping.settle(s);
        List<SupplyLine> own = goods.own(s.getId());
        projection.recount(s, own);
        s.costsChanged();
        return own;
    }

    private List<String> warnings(Supply from, Supply to, SupplyLine line) {
        List<String> out = new ArrayList<>();
        if (store.paid(from.getBatchId())) {
            out.add("EXPENSES_STAY");
        }
        if (line.waiting() > 0 && from.isPreorderEnabled() && !to.isPreorderEnabled()) {
            out.add("PREORDER_OFF");
        }
        return out;
    }

    /** Before the first box a supply only expects its goods: a line is moved between such by a transfer. */
    private void requireReceived(Supply s) {
        SupplyDiscrepancies.requireAccounting(s);
        if (s.getPhase() == Supply.Phase.FIXED) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
        boxes.requireNoOpenBox(s.getId());
    }

    private SupplyCorrectionPreview shown(Done d) {
        return d.seen().signed(tokens.token(d.state(), d.seen().expires()));
    }

    private static SupplyCorrected told(Done d) {
        SupplyCorrectionPreview p = d.seen();
        return new SupplyCorrected("SUPPLY", d.what().about(), p.was(), p.became(), null, d.units(), p.sold(), p.profitBeforeMinor(), p.profitAfterMinor(), p.sales());
    }
}
