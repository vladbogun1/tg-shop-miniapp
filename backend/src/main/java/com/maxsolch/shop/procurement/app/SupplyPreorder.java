package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopCard;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.BoxGoods.Face;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.app.SupplyPreorderViews.SupplyPreorderPreview;
import com.maxsolch.shop.procurement.app.SupplyPreorderViews.SupplyPreorderRefusal;
import com.maxsolch.shop.procurement.app.SupplyPreorderViews.SupplyPreorderRow;
import com.maxsolch.shop.procurement.app.SupplyPreorderViews.SupplyPreorderTerms;
import com.maxsolch.shop.procurement.domain.BatchQueue;
import com.maxsolch.shop.procurement.domain.Lines;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.PreorderBatch.EtaMode;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Opens the goods of a fixed supply for orders before they come, or stops taking new ones. It is opened only when there is something to
 * promise: a term, and a card customers see. Closing it sends nobody away.
 */
@Service
public class SupplyPreorder {

    static final int HOLD_HOURS_MOST = 168;

    private final SupplyCommands commands;
    private final SupplyRepository supplies;
    private final PreorderBatchRepository batches;
    private final SupplyBoxes boxes;
    private final BoxGoods names;
    private final ProcurementCatalog catalog;
    private final BatchQueue queue;
    private final ReceiptTokens tokens;
    private final SiteRevalidator site;
    private final Clock clock;

    public SupplyPreorder(SupplyCommands commands, SupplyRepository supplies, PreorderBatchRepository batches, SupplyBoxes boxes, BoxGoods names,
                          ProcurementCatalog catalog, BatchQueue queue, ReceiptTokens tokens, SiteRevalidator site, Clock clock) {
        this.commands = commands;
        this.supplies = supplies;
        this.batches = batches;
        this.boxes = boxes;
        this.names = names;
        this.catalog = catalog;
        this.queue = queue;
        this.tokens = tokens;
        this.site = site;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SupplyPreorderPreview preview(long id, SupplyPreorderTerms next) {
        requireSense(next);
        Supply s = supplies.findById(id).filter(x -> !x.deleted()).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        requireExpected(s);
        return look(s, batches.findById(s.getBatchId()).orElseThrow(), next);
    }

    public SupplyMutation set(long id, UUID key, Long version, SupplyPreorderTerms next, String token) {
        requireSense(next);
        return commands.run(id, new Command(key, version, "PREORDER", Arrays.asList(next, token)), s -> {
            requireExpected(s);
            PreorderBatch b = batches.findForUpdate(s.getBatchId()).orElseThrow();
            SupplyReceiving.requireReceivable(s, b);
            if (next.equals(terms(s, b))) {
                return Outcome.same();
            }
            SupplyPreorderPreview now = look(s, b, next);
            if (!now.refused().isEmpty()) {
                throw new DomainException.Conflict(SupplyError.PREORDER_NOT_ALLOWED).withDetails(Map.of("refused", now.refused()));
            }
            if (!tokens.good(token, state(now))) {
                throw new DomainException.Conflict(SupplyError.PREVIEW_CHANGED).withDetails(Map.of("preview", now));
            }
            s.preorder(next.enabled());
            b.setPreorderOpen(next.enabled());
            b.setDistribution(next.distribution().name());
            b.setHoldHours(next.holdHours());
            batches.save(b);
            site.allChanged();
            return Outcome.of(SupplyChange.note((next.enabled() ? "ON" : "OFF") + " · " + next.distribution() + " · " + next.holdHours()));
        });
    }

    /** null — not fixed yet. */
    static SupplyPreorderTerms terms(Supply s, PreorderBatch b) {
        return b == null ? null : new SupplyPreorderTerms(s.isPreorderEnabled(), b.distributionEnum(), b.getHoldHours());
    }

    private static void requireSense(SupplyPreorderTerms t) {
        if (t == null || t.distribution() == null || t.holdHours() < 1 || t.holdHours() > HOLD_HOURS_MOST) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
    }

    private static void requireExpected(Supply s) {
        if (!s.getPhase().expected()) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
    }

    private SupplyPreorderPreview look(Supply s, PreorderBatch b, SupplyPreorderTerms next) {
        List<SupplyPreorderRow> rows = rows(s);
        Set<SupplyPreorderRefusal> refused = EnumSet.noneOf(SupplyPreorderRefusal.class);
        if (next.enabled() && !s.isPreorderEnabled()) {
            if (b.etaModeEnum() == EtaMode.HIDDEN) {
                refused.add(SupplyPreorderRefusal.NO_TERM);
            }
            if (rows.stream().noneMatch(SupplyPreorderRow::shown)) {
                refused.add(SupplyPreorderRefusal.NOTHING_SHOWN);
            }
        }
        Instant expires = clock.instant().plus(ReceiptTokens.LIFE);
        SupplyPreorderPreview p = new SupplyPreorderPreview(null, expires, terms(s, b), next, rows, rows.stream().mapToInt(SupplyPreorderRow::people).sum(),
                refused);
        return refused.isEmpty() ? new SupplyPreorderPreview(tokens.token(state(p), expires), expires, p.now(), next, rows, p.people(), refused) : p;
    }

    private List<SupplyPreorderRow> rows(Supply s) {
        Map<String, List<SupplyLine>> goods = boxes.own(s.getId()).stream().filter(l -> l.waiting() > 0)
                .collect(Collectors.groupingBy(BoxGoods::key, TreeMap::new, Collectors.toList()));
        Map<String, Face> faces = names.faces(goods.keySet());
        Map<UUID, ShopCard> cards = catalog.all().stream().collect(Collectors.toMap(ShopCard::id, Function.identity()));
        Map<String, long[]> waiting = queue.waitingByLine();
        return goods.entrySet().stream().map(e -> {
            SupplyLine l = e.getValue().getFirst();
            Face f = faces.getOrDefault(e.getKey(), new Face(null, null, null));
            ShopCard c = cards.get(l.product());
            long[] people = waiting.get(Lines.key(l.getProductId(), l.getVariantId()));
            return new SupplyPreorderRow(e.getKey(), f.title(), f.variant(), f.picture(), e.getValue().stream().mapToInt(SupplyLine::waiting).sum(),
                    people == null ? 0 : (int) people[0], c != null && c.active() && !c.archived() && c.priceMinor() > 0);
        }).toList();
    }

    /** What the person agreed to. One more person in the queue changes nothing here. */
    private static String state(SupplyPreorderPreview p) {
        return "preorder|" + p.now() + "|" + p.next() + "|" + p.rows().stream().map(r -> List.of(r.goods(), r.units(), r.shown())).toList();
    }
}
