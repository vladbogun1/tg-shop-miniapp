package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.inventory.app.WrongGoods;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.CorrectionStep.Righted;
import com.maxsolch.shop.procurement.app.CorrectionStep.Work;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrection;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionKind;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionPreview;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCorrected;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyEventStore.Marks;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * «Исправить»: something about goods that were ordered or have come was written down wrong. It is put right where it was wrong, and
 * everything that follows from it — the shares of the expenses, the cost of what is on the shelf and of what is sold — is counted again.
 * The order of a customer, its receipt and the money paid for it never change.
 *
 * <p>What it does is seen first: the very same change is made and taken back, so the preview cannot differ from the result.
 */
@Service
public class SupplyCorrections {

    private record Done(Righted what, SupplyCorrectionPreview seen, String state) {
    }

    private final SupplyCommands commands;
    private final Map<SupplyCorrectionKind, CorrectionStep> steps;
    private final PreorderBatchRepository batches;
    private final SupplyLineRepository lines;
    private final SupplyBoxes boxes;
    private final Products products;
    private final WrongGoods sold;
    private final SupplyMemory memory;
    private final ReceiptExpenses expenses;
    private final CorrectionImpact impact;
    private final SupplyProjection projection;
    private final SupplyAccess access;
    private final SiteRevalidator site;
    private final ReceiptTokens tokens;
    private final SupplyJson json;
    private final Clock clock;

    SupplyCorrections(SupplyCommands commands, List<CorrectionStep> steps, PreorderBatchRepository batches, SupplyLineRepository lines, SupplyBoxes boxes,
                      Products products, WrongGoods sold, SupplyMemory memory, ReceiptExpenses expenses, CorrectionImpact impact, SupplyProjection projection, SupplyAccess access,
                      SiteRevalidator site, ReceiptTokens tokens, SupplyJson json, Clock clock) {
        this.commands = commands;
        this.steps = steps.stream().collect(Collectors.toMap(CorrectionStep::kind, Function.identity()));
        this.batches = batches;
        this.lines = lines;
        this.boxes = boxes;
        this.products = products;
        this.sold = sold;
        this.memory = memory;
        this.expenses = expenses;
        this.impact = impact;
        this.projection = projection;
        this.access = access;
        this.site = site;
        this.tokens = tokens;
        this.json = json;
        this.clock = clock;
    }

    public SupplyCorrectionPreview preview(long id, SupplyCorrection c) {
        requireAsked(c);
        Done d = commands.rehearse(id, s -> right(s, c));
        return d.what() == null ? d.seen() : shown(d);
    }

    public SupplyMutation apply(long id, UUID key, Long version, SupplyCorrection c, String token) {
        requireAsked(c);
        String why = SupplyReason.required(c.reason());
        return commands.run(id, new Command(key, version, "CORRECTION", Arrays.asList(c, token)), s -> {
            Done d = right(s, c);
            if (d.what() == null) {
                return Outcome.same();
            }
            if (d.what().price() != null && c.price() == null) {
                throw new DomainException.Conflict(SupplyError.PRICE_CONFIRMATION_REQUIRED).withDetails(Map.of("preview", shown(d)));
            }
            if (!tokens.good(token, d.state())) {
                throw new DomainException.Conflict(SupplyError.PREVIEW_CHANGED).withDetails(Map.of("preview", shown(d)));
            }
            if (d.what().forgotten() != null) {
                memory.forgotten(s, d.what().forgotten());
            }
            if (!c.kind().money()) {
                site.allChanged();
            }
            return Outcome.of(SupplyChange.corrected(told(c, d))).because(why)
                    .warning((access.finance() ? d.what().warnings() : SupplyCorrectionViews.withoutPurchase(d.what().warnings())).toArray(String[]::new))
                    .marked(new Marks(d.what().lineId(), null, d.what().forgotten(), null));
        });
    }

    private void requireAsked(SupplyCorrection c) {
        if (c == null || c.kind() == null) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        if (c.kind().money()) {
            access.requireFinance();
        }
    }

    private Done right(Supply s, SupplyCorrection c) {
        if (s.getBatchId() == null) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
        PreorderBatch batch = batches.findForUpdate(s.getBatchId()).orElseThrow();
        requirePossible(s, batch);
        long revision = s.getCostRev();
        Work w = new Work(s, batch, boxes.own(s.getId()), c, clock.instant());
        CorrectionStep step = steps.get(c.kind());
        sold.hold(step.orders(w));
        // in the order of the text of the id, like everywhere; the lots are read only after it
        step.goods(w).stream().distinct().sorted(Comparator.comparing(UUID::toString)).forEach(p -> products.findByIdForUpdate(UuidUtil.toBytes(p)));
        CorrectionImpact.Seen before = impact.now(s, w.own());
        Righted what = step.apply(w);
        if (what == null) {
            return new Done(null, CorrectionImpact.NOTHING, null);
        }
        List<SupplyLine> own = boxes.own(s.getId());
        expenses.spread(s.getBatchId(), own);
        projection.recount(s, own);
        s.costsChanged();
        lines.flush();                                  // the sales are counted by plain SQL
        SupplyCorrectionPreview seen = impact.between(before, impact.now(s, own), what, clock.instant().plus(ReceiptTokens.LIFE));
        return new Done(what, seen, state(s, revision, c, seen));
    }

    /** What the person agreed to: the change and what every unit costs after it. A sale made meanwhile changes nothing here. */
    private String state(Supply s, long revision, SupplyCorrection c, SupplyCorrectionPreview p) {
        return "correction|" + s.getId() + "|" + revision + "|" + json.write(Arrays.asList(c.kind(), c.lineId(), c.documentId(), c.sales(), p.was(), p.became(),
                p.rows(), p.warnings()));
    }

    private SupplyCorrectionPreview shown(Done d) {
        SupplyCorrectionPreview p = d.seen().signed(tokens.token(d.state(), d.seen().expires()));
        return access.finance() ? p : p.withoutMoney();
    }

    /** The lines of a supply of the old screen are also its plan until the first box: the version before could still receive it by them. */
    private void requirePossible(Supply s, PreorderBatch batch) {
        SupplyDiscrepancies.requireAccounting(s);
        SupplyReceiving.requireReceivable(s, batch);
        if (s.getPhase() == Supply.Phase.FIXED && Boolean.TRUE.equals(json.read(s.getDetails(), SupplyDetails.class).legacy())) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
    }

    private static SupplyCorrected told(SupplyCorrection c, Done d) {
        SupplyCorrectionPreview p = d.seen();
        return new SupplyCorrected(c.kind().name(), d.what().about(), p.was(), p.became(), c.currency(), p.rows().stream().mapToInt(r -> r.cameAfter()).sum(), p.sold(),
                p.profitBeforeMinor(), p.profitAfterMinor(), p.sales());
    }

    static SupplyLine line(Work w) {
        return w.own().stream().filter(l -> String.valueOf(l.getId()).equals(w.asked().lineId())).findFirst()
                .orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
    }

    static String name(SupplyLine l) {
        String title = l.getTitleRu() != null ? l.getTitleRu() : l.getTitleOriginal();
        String variant = l.getVariantRu() != null ? l.getVariantRu() : l.getVariantOriginal();
        return variant == null ? title : title + " · " + variant;
    }
}
