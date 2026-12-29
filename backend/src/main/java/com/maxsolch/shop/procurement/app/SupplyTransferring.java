package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Joint;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyDocument.OrderHead;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.SupplyShipment;
import com.maxsolch.shop.procurement.domain.evidence.LineParts;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyBatchStore;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * «Перенести в другую поставку», «Разделить поставку»: some of the goods come with another parcel. A draft gives away whole orders. In a
 * fixed one the lines stay where they were bought and say where they went; the other supply expects the same units at the same cost. It
 * works both ways until the goods come.
 */
@Service
public class SupplyTransferring {

    private final SupplyCommands commands;
    private final SupplyAccess access;
    private final SupplyRegrouping regrouping;
    private final SupplyDraftMoves drafts;
    private final SupplyOpening opening;
    private final SupplyDelivery delivery;
    private final SupplyRepository supplies;
    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final PreorderBatchRepository batches;
    private final SupplyBatchStore store;
    private final SiteRevalidator site;
    private final CurrentActor actor;
    private final SupplyJson json;
    private final Clock clock;
    private final ShopZone zone;

    public SupplyTransferring(SupplyCommands commands, SupplyAccess access, SupplyRegrouping regrouping, SupplyDraftMoves drafts, SupplyOpening opening,
                              SupplyDelivery delivery, SupplyRepository supplies, SupplyDocumentRepository documents, SupplyLineRepository lines,
                              PreorderBatchRepository batches, SupplyBatchStore store, SiteRevalidator site, CurrentActor actor, SupplyJson json, Clock clock,
                              ShopZone zone) {
        this.commands = commands;
        this.access = access;
        this.regrouping = regrouping;
        this.drafts = drafts;
        this.opening = opening;
        this.delivery = delivery;
        this.supplies = supplies;
        this.documents = documents;
        this.lines = lines;
        this.batches = batches;
        this.store = store;
        this.site = site;
        this.actor = actor;
        this.json = json;
        this.clock = clock;
        this.zone = zone;
    }

    /** @param target null — a new supply is made for the goods */
    public SupplyRegrouped transfer(long id, java.util.UUID key, Long version, Long target, Long targetVersion, List<Long> lineIds) {
        Set<Long> asked = asked(lineIds);
        return commands.together(id, new Command(key, version, "TRANSFER", asked.stream().sorted().toList()), other(target, targetVersion), all -> {
            Supply from = all.get(id);
            access.requireChange(from);
            Supply to = target == null ? null : all.get(target);
            if (to != null) {
                access.requireChange(to);
            }
            List<SupplyLine> own = lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(id);
            List<SupplyLine> chosen = chosen(own, asked);
            List<String> warnings = new ArrayList<>();
            if (from.getPhase().draft()) {
                to = draft(from, to, own, asked);
            } else {
                to = fixed(from, to, own, chosen, warnings);
                site.allChanged();
            }
            return joint(from, to, chosen, warnings);
        });
    }

    /** The goods go back to the supply they were bought with. @param source which */
    public SupplyRegrouped takeBack(long id, java.util.UUID key, Long version, Long source, Long sourceVersion, List<Long> lineIds) {
        Set<Long> asked = asked(lineIds);
        if (source == null) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return commands.together(id, new Command(key, version, "TRANSFER_UNDO", asked.stream().sorted().toList()), other(source, sourceVersion), all -> {
            Supply here = all.get(id);
            Supply home = all.get(source);
            access.requireChange(here);
            access.requireChange(home);
            List<SupplyLine> chosen = chosen(lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(id), asked);
            Map<Long, SupplyLine> parents = lines.findAllById(chosen.stream().map(SupplyLine::getParentId).filter(Objects::nonNull).toList()).stream()
                    .collect(Collectors.toMap(SupplyLine::getId, p -> p));
            if (parents.values().stream().anyMatch(p -> p.getSupplyId() == id)) {                 // divided here since: joined first
                throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
            }
            if (chosen.stream().anyMatch(l -> l.getParentId() == null || parents.get(l.getParentId()).getSupplyId() != source)) {
                throw new DomainException.Conflict(SupplyError.ALREADY_RESOLVED);
            }
            regrouping.requireFree(here, chosen);
            regrouping.requireReturn(home);
            if (chosen.stream().anyMatch(l -> !samePrice(l, parents.get(l.getParentId())))) {
                throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
            }
            lockBatches(here, home);
            Instant now = clock.instant();
            chosen.forEach(l -> {
                l.cancelled(now);
                parents.get(l.getParentId()).wholeAgain(now);
            });
            emptied(here, chosen, now);
            regrouping.settle(home);
            site.allChanged();
            return joint(here, home, chosen, List.of());
        });
    }

    /** The price or the rate was corrected in one of the supplies only: the line at home still has the other one. */
    private static boolean samePrice(SupplyLine here, SupplyLine home) {
        return Objects.equals(here.getNetFxMinor(), home.getNetFxMinor()) && Objects.equals(here.getNetUahMinor(), home.getNetUahMinor());
    }

    private Joint joint(Supply from, Supply to, List<SupplyLine> chosen, List<String> warnings) {
        int units = chosen.stream().mapToInt(l -> l.getQtyOrdered() == null ? 0 : l.getQtyOrdered()).sum();
        return new Joint(Outcome.of(SupplyChange.note("→ " + to.getId() + ": " + units)).warning(warnings.toArray(String[]::new)),
                Map.of(to, Outcome.of(SupplyChange.note("← " + from.getId() + ": " + units))));
    }

    private Supply draft(Supply from, Supply to, List<SupplyLine> own, Set<Long> asked) {
        Set<Long> docs = own.stream().filter(l -> asked.contains(l.getId())).map(SupplyLine::getDocumentId).collect(Collectors.toSet());
        if (own.stream().anyMatch(l -> docs.contains(l.getDocumentId()) && l.getState() == SupplyLine.State.ACTIVE && !asked.contains(l.getId()))) {
            throw new DomainException.Conflict(SupplyError.WHOLE_ORDER);
        }
        if (own.stream().allMatch(l -> docs.contains(l.getDocumentId()))) {
            throw new DomainException.Conflict(SupplyError.NOTHING_LEFT);
        }
        Supply other = to == null ? fresh(from, SupplyDetails.EMPTY) : to;
        drafts.move(from, other, docs, to == null);
        return other;
    }

    private Supply fixed(Supply from, Supply to, List<SupplyLine> own, List<SupplyLine> chosen, List<String> warnings) {
        regrouping.requireFree(from, chosen);
        if (to != null) {
            regrouping.requireWaiting(to);
        }
        if (from.getPhase() == Supply.Phase.FIXED && own.stream().noneMatch(l -> l.waiting() > 0 && !chosen.contains(l))) {
            throw new DomainException.Conflict(SupplyError.NOTHING_LEFT);
        }
        Instant now = clock.instant();
        Supply other = to;
        if (to == null) {
            PreorderBatch b = batches.findForUpdate(from.getBatchId()).orElseThrow();
            SupplyReceiving.requireReceivable(from, b);
            SupplyShipment x = SupplyDelivery.known(json.read(from.getDetails(), SupplyDetails.class), b);
            SupplyShipment promised = new SupplyShipment(x.eta(), x.from(), x.to(), null, null, null);         // the parcel is another one
            other = fresh(from, SupplyDetails.EMPTY.shipped(promised));
            other.partOf(from);
            opening.open(other, now);
            delivery.batch(batches.findForUpdate(other.getBatchId()).orElseThrow(), other.getTransport(), promised);
        } else {
            lockBatches(from, to);
            if (from.isPreorderEnabled() && !to.isPreorderEnabled()) {
                warnings.add("PREORDER_OFF");
            }
        }
        carry(other, chosen, now);
        regrouping.settle(from);
        if (store.paid(from.getBatchId())) {
            warnings.add("EXPENSES_STAY");
        }
        return other;
    }

    /** One document for the goods of each order: it carries them, the order itself stays with the pictures. */
    private void carry(Supply to, List<SupplyLine> chosen, Instant now) {
        Map<Long, List<SupplyLine>> byOrder = chosen.stream().collect(Collectors.groupingBy(SupplyLine::getDocumentId, TreeMap::new, Collectors.toList()));
        byOrder.forEach((order, goods) -> {
            SupplyDocument of = documents.findById(order).orElseThrow();
            long gross = goods.stream().mapToLong(l -> l.getGrossFxMinor() == null ? 0 : l.getGrossFxMinor()).sum();
            long net = goods.stream().mapToLong(l -> l.getNetFxMinor() == null ? 0 : l.getNetFxMinor()).sum();
            SupplyDocument d = SupplyDocument.of(to.getId(), actor.userId(), SupplyDocument.State.REVIEW, null, now);
            d.reviewed(new OrderHead(of.getSupplierId(), null, null, true, of.getOrderedOn(), of.getCurrency(), of.getFxRate(), of.getRateOn(), of.getRateSource(),
                    gross, net, null), json.write(OrderEvidence.NONE), SupplyDocument.State.FIXED, now);
            long id = documents.save(d).getId();
            for (SupplyLine l : goods) {
                int no = lines.findByParentIdOrderById(l.getId()).size() + 1;
                lines.save(l.part(to.getId(), id, LineParts.key(l.getSourceKey(), no), 1, l.getQtyOrdered(), now));
                l.divided(now);
            }
        });
    }

    /** What came with the transfer is gone again: its documents, and the supply itself when nothing else was in it. */
    private void emptied(Supply s, List<SupplyLine> gone, Instant now) {
        List<SupplyLine> own = lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(s.getId());
        Set<Long> live = own.stream().filter(l -> l.getState() != SupplyLine.State.CANCELLED).map(SupplyLine::getDocumentId).collect(Collectors.toSet());
        gone.stream().map(SupplyLine::getDocumentId).distinct().filter(d -> !live.contains(d)).forEach(d -> documents.findById(d).orElseThrow().excluded(now));
        if (own.stream().anyMatch(l -> l.getState() == SupplyLine.State.ACTIVE)) {
            regrouping.settle(s);
            return;
        }
        if (s.getPhase() != Supply.Phase.FIXED || store.paid(s.getBatchId())) {
            throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
        }
        store.cancel(s.getBatchId(), "Товары вернулись в свою поставку", now);
        s.cancelled();
    }

    private Supply fresh(Supply from, SupplyDetails details) {
        return supplies.save(Supply.open(from.getOwnerId() == null ? actor.userId() : from.getOwnerId(), Supplies.title(zone.today(clock)), null, Supply.Phase.REVIEW,
                json.write(details), clock.instant()));
    }

    private void lockBatches(Supply a, Supply b) {
        List.of(a, b).stream().sorted(java.util.Comparator.comparing(Supply::getBatchId)).forEach(s -> {
            PreorderBatch batch = batches.findForUpdate(s.getBatchId()).orElseThrow();
            if (s.getPhase() != Supply.Phase.RECEIVED) {
                SupplyReceiving.requireReceivable(s, batch);
            }
        });
    }

    private static List<SupplyLine> chosen(List<SupplyLine> own, Set<Long> asked) {
        List<SupplyLine> found = own.stream().filter(l -> asked.contains(l.getId())).toList();
        if (found.size() != asked.size()) {
            throw new DomainException.NotFound(SupplyError.NOT_FOUND);
        }
        return found;
    }

    private static Set<Long> asked(List<Long> lineIds) {
        if (lineIds == null || lineIds.isEmpty() || lineIds.stream().anyMatch(Objects::isNull)) {
            throw new DomainException.BadRequest(SupplyError.NO_EXPECTED_LINES);
        }
        return new HashSet<>(lineIds);
    }

    private static Map<Long, Long> other(Long id, Long version) {
        Map<Long, Long> one = new TreeMap<>();
        if (id != null) {
            one.put(id, version);
        }
        return one;
    }
}
