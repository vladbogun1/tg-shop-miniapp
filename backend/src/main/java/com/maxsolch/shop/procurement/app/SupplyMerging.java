package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Joint;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.DraftGoods;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.SupplyMerge;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyBatchStore;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * «Объединить поставки»: what was entered twice comes in one parcel. The orders go over whole, with their numbers, pictures and
 * expenses; the emptied supply stays and leads to the other one. Every expense is still carried by the goods it was paid for.
 */
@Service
public class SupplyMerging {

    private final SupplyCommands commands;
    private final SupplyAccess access;
    private final SupplyRegrouping regrouping;
    private final SupplyDraftMoves drafts;
    private final SupplyReview review;
    private final ReceiptExpenses expenses;
    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final PreorderBatchRepository batches;
    private final SupplyBatchStore store;
    private final SiteRevalidator site;
    private final CurrentActor actor;
    private final SupplyJson json;
    private final Clock clock;

    public SupplyMerging(SupplyCommands commands, SupplyAccess access, SupplyRegrouping regrouping, SupplyDraftMoves drafts, SupplyReview review,
                         ReceiptExpenses expenses, SupplyDocumentRepository documents, SupplyLineRepository lines, PreorderBatchRepository batches,
                         SupplyBatchStore store, SiteRevalidator site, CurrentActor actor, SupplyJson json, Clock clock) {
        this.commands = commands;
        this.access = access;
        this.regrouping = regrouping;
        this.drafts = drafts;
        this.review = review;
        this.expenses = expenses;
        this.documents = documents;
        this.lines = lines;
        this.batches = batches;
        this.store = store;
        this.site = site;
        this.actor = actor;
        this.json = json;
        this.clock = clock;
    }

    /** @param others the supplies that become a part of this one, with the versions seen */
    public SupplyRegrouped merge(long id, UUID key, Long version, Map<Long, Long> others) {
        access.requireFinance();
        if (others.isEmpty()) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return commands.together(id, new Command(key, version, "MERGE", null), others, all -> {
            Supply to = all.get(id);
            List<Supply> from = all.values().stream().filter(s -> s != to).toList();
            List<String> warnings = new ArrayList<>();
            if (!to.getPhase().draft()) {
                regrouping.requireWaiting(to);
                from.forEach(this::requireAllFree);
                lockBatches(all.values());
                if (!to.isPreorderEnabled() && from.stream().anyMatch(Supply::isPreorderEnabled)) {
                    warnings.add("PREORDER_OFF");
                }
                site.allChanged();
            }
            Map<Supply, Outcome> changed = new LinkedHashMap<>();
            for (Supply s : from) {
                SupplyMerge m = to.getPhase().draft() ? draft(s, to) : fixed(s, to);
                List<SupplyMerge> next = new ArrayList<>(details(to).merges());
                next.add(m);
                to.remembers(json.write(details(to).merges(next)));
                s.merged(id);
                changed.put(s, Outcome.of(SupplyChange.note("→ " + id)));
            }
            return new Joint(Outcome.of(SupplyChange.note(from.stream().map(s -> "← " + s.getId()).collect(Collectors.joining(", "))))
                    .warning(warnings.toArray(String[]::new)), changed);
        });
    }

    /** «Отменить объединение»: the last one first, while nothing stands on it. */
    public SupplyRegrouped undo(long id, UUID key, Long version, long merged, Long mergedVersion) {
        access.requireFinance();
        Map<Long, Long> other = new HashMap<>();
        other.put(merged, mergedVersion);
        return commands.together(id, new Command(key, version, "MERGE_UNDO", null), other, all -> {
            Supply to = all.get(id);
            Supply back = all.get(merged);
            List<SupplyMerge> merges = details(to).merges();
            SupplyMerge last = merges.stream().filter(SupplyMerge::live).reduce((a, b) -> b).orElse(null);
            if (last == null || merges.stream().noneMatch(m -> m.live() && m.supply() == merged)) {
                throw new DomainException.Conflict(SupplyError.ALREADY_RESOLVED);
            }
            if (last.supply() != merged || last.draft() != to.getPhase().draft()) {
                throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
            }
            if (last.draft()) {
                undoDraft(to, back, last);
            } else {
                undoFixed(to, back, last);
                site.allChanged();
            }
            Instant now = clock.instant();
            to.remembers(json.write(details(to).merges(merges.stream().map(m -> m == last ? m.undone(now) : m).toList())));
            return new Joint(Outcome.of(SupplyChange.note("→ " + merged)), Map.of(back, Outcome.of(SupplyChange.note("← " + id))));
        });
    }

    private SupplyMerge draft(Supply from, Supply to) {
        List<Long> docs = ids(documents.lockOf(from.getId()));
        List<String> took = drafts.move(from, to, Set.copyOf(docs), false);
        return new SupplyMerge(from.getId(), true, docs, null, null, took, actor.userId(), clock.instant(), null);
    }

    private void undoDraft(Supply to, Supply back, SupplyMerge m) {
        List<SupplyDocument> here = documents.lockOf(to.getId());
        Set<Long> files = here.stream().filter(d -> m.documents().contains(d.getId())).flatMap(d -> json.read(d.getFileManifest(), SupplyPages.class).pages().stream())
                .map(p -> p.fileId()).collect(Collectors.toSet());
        // the review may have put an order found on the same pictures into another row
        Set<Long> go = here.stream().filter(d -> m.documents().contains(d.getId())).map(SupplyDocument::getId).collect(Collectors.toSet());
        SupplyDetails was = details(back);
        boolean manual = here.stream().anyMatch(d -> go.contains(d.getId()) && DraftGoods.TYPED.equals(drafts.key(d)));
        back.unmerged(true);
        // what it knew about its orders is old by now: they bring the words said since
        back.remembers(json.write(was.give(DraftGoods.of(was, Set.copyOf(m.documents()), files, manual))));
        drafts.move(to, back, go, false);
        Map<String, Fact> gone = new HashMap<>();
        m.took().forEach(k -> gone.put(k, null));
        if (!gone.isEmpty()) {
            review.run(to, details(to).with(gone));
        }
    }

    private void requireAllFree(Supply s) {
        regrouping.requireWaiting(s);
        if (details(s).cards().busy()) {
            throw new DomainException.Conflict(SupplyError.CARDS_BUSY);
        }
    }

    private SupplyMerge fixed(Supply from, Supply to) {
        List<SupplyLine> goods = own(from);
        List<SupplyDocument> docs = documents.lockOf(from.getId());
        List<SupplyMerge.Paid> kept = expenses.pin(to.getBatchId(), live(own(to)));
        List<SupplyMerge.Paid> paid = expenses.pin(from.getBatchId(), live(goods));
        expenses.carry(from.getBatchId(), to.getBatchId());
        Instant now = clock.instant();
        goods.forEach(l -> l.movesTo(to.getId(), now));
        docs.forEach(d -> d.movesTo(to.getId(), now));
        store.cancel(from.getBatchId(), "Объединена с поставкой №" + to.getId(), now);
        return new SupplyMerge(from.getId(), false, ids(docs), paid, kept, null, actor.userId(), now, null);
    }

    private void undoFixed(Supply to, Supply back, SupplyMerge m) {
        regrouping.requireWaiting(to);
        lockBatches(List.of(to, back));
        List<SupplyLine> all = own(to);
        List<SupplyLine> goods = all.stream().filter(l -> m.documents().contains(l.getDocumentId())).toList();
        Set<Long> rest = live(all.stream().filter(l -> !goods.contains(l)).toList());
        if (live(goods).isEmpty() || rest.isEmpty() || !expenses.putBack(to.getBatchId(), back.getBatchId(), m.paid(), live(goods), m.pinned(), rest)) {
            throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
        }
        Instant now = clock.instant();
        goods.forEach(l -> l.movesTo(back.getId(), now));
        documents.lockOf(to.getId()).stream().filter(d -> m.documents().contains(d.getId())).forEach(d -> d.movesTo(back.getId(), now));
        store.restore(back.getBatchId(), back.getTransport().name(), back.isPreorderEnabled());
        back.unmerged(false);
    }

    /** The batch of a merged supply is cancelled and is only locked. */
    private void lockBatches(java.util.Collection<Supply> all) {
        TreeMap<Long, Supply> byBatch = new TreeMap<>(Comparator.naturalOrder());
        all.forEach(s -> byBatch.put(s.getBatchId(), s));
        byBatch.forEach((batch, s) -> {
            var b = batches.findForUpdate(batch).orElseThrow();
            if (s.getPhase() != Supply.Phase.MERGED) {
                SupplyReceiving.requireReceivable(s, b);
            }
        });
    }

    private static Set<Long> live(List<SupplyLine> all) {
        return all.stream().filter(l -> l.getState() == SupplyLine.State.ACTIVE).map(SupplyLine::getId).collect(Collectors.toSet());
    }

    private static List<Long> ids(List<SupplyDocument> docs) {
        return docs.stream().map(SupplyDocument::getId).toList();
    }

    private List<SupplyLine> own(Supply s) {
        return lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(s.getId());
    }

    private SupplyDetails details(Supply s) {
        return json.read(s.getDetails(), SupplyDetails.class);
    }
}
