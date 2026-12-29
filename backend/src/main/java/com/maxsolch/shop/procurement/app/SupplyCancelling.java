package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyCancelPreview;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyQueueAction;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.app.SupplyGivingUp.Loss;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyClosing;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyBatchStore;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * «Не приедет»: a fixed order, or a part of it, is given up. When nothing of it came and nothing is left, the supply is cancelled
 * whole and its lines stay as they were; otherwise the units are closed and what came stays. Both ways lead back.
 */
@Service
public class SupplyCancelling {

    private final SupplyCommands commands;
    private final SupplyAccess access;
    private final SupplyGivingUp givingUp;
    private final SupplyRepository supplies;
    private final SupplyDocumentRepository documents;
    private final PreorderBatchRepository batches;
    private final SupplyBatchStore store;
    private final SupplyBoxes boxes;
    private final SupplyOrderNumbers numbers;
    private final SupplyRegrouping regrouping;
    private final SiteRevalidator site;
    private final CurrentActor actor;
    private final SupplyJson json;
    private final Clock clock;

    public SupplyCancelling(SupplyCommands commands, SupplyAccess access, SupplyGivingUp givingUp, SupplyRepository supplies, SupplyDocumentRepository documents,
                            PreorderBatchRepository batches, SupplyBatchStore store, SupplyBoxes boxes, SupplyOrderNumbers numbers, SupplyRegrouping regrouping,
                            SiteRevalidator site, CurrentActor actor, SupplyJson json, Clock clock) {
        this.commands = commands;
        this.access = access;
        this.givingUp = givingUp;
        this.supplies = supplies;
        this.documents = documents;
        this.batches = batches;
        this.store = store;
        this.boxes = boxes;
        this.numbers = numbers;
        this.regrouping = regrouping;
        this.site = site;
        this.actor = actor;
        this.json = json;
        this.clock = clock;
    }

    /** @param lineIds empty — everything that has not come */
    @Transactional(readOnly = true)
    public SupplyCancelPreview preview(long id, List<Long> lineIds) {
        Supply s = supplies.findById(id).filter(x -> !x.deleted()).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        access.requireChange(s);
        return givingUp.preview(s, givingUp.of(s, lineIds, false));
    }

    /** @param lost the supplier keeps the money for the goods that will not come; asked only when a part of the supply stays */
    public SupplyMutation cancel(long id, UUID key, Long version, List<Long> lineIds, SupplyQueueAction action, boolean lost, String reason, String token) {
        String why = SupplyReason.required(reason);
        return commands.run(id, new Command(key, version, "CANCEL", Arrays.asList(lineIds, action, lost, why, token)), s -> {
            access.requireChange(s);
            if (!s.getPhase().expected()) {
                throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
            }
            PreorderBatch b = batches.findForUpdate(s.getBatchId()).orElseThrow();
            SupplyReceiving.requireReceivable(s, b);
            Loss loss = givingUp.of(s, lineIds, true);
            givingUp.requireSeen(s, loss, token, action);
            Instant now = clock.instant();
            boolean paid = loss.whole() && store.paid(b.getId());
            if (loss.whole() && lost) {
                throw new DomainException.BadRequest(SupplyError.VALIDATION);
            }
            if (loss.whole()) {
                documents.lockOf(id).forEach(d -> d.orderLive(false));
                store.cancel(b.getId(), why, now);
                s.cancelled();
            } else {
                close(s, loss.lines(), lost, why, now);
            }
            givingUp.tell(loss, action, now);
            site.allChanged();
            Outcome o = Outcome.of(SupplyChange.note(loss.whole() ? "WHOLE" : units(loss.lines()))).because(why);
            return paid ? o.warning("EXPENSES_STAY") : o;
        });
    }

    private static String units(List<SupplyLine> lines) {
        return String.valueOf(lines.stream().mapToInt(SupplyLine::getQtyClosed).sum());
    }

    private void close(Supply s, List<SupplyLine> lines, boolean lost, String why, Instant now) {
        SupplyDetails d = details(s);
        List<SupplyClosing> all = new ArrayList<>(d.closings());
        all.add(new SupplyClosing(all.size() + 1, lines.stream().collect(Collectors.toMap(SupplyLine::getId, SupplyLine::waiting)), why, actor.userId(), now, null,
                lost));
        lines.forEach(l -> l.closed(l.waiting(), now));
        s.remembers(json.write(d.closings(all)));
        regrouping.settle(s);
    }

    /** «Вернуть ожидание». The people who left the queue are not put back: they were told. @param closing null — the whole supply was cancelled */
    public SupplyMutation restore(long id, UUID key, Long version, Integer closing) {
        return commands.run(id, new Command(key, version, "CANCEL_UNDO", closing), s -> {
            access.requireChange(s);
            if (closing == null) {
                whole(s);
            } else {
                part(s, closing);
            }
            site.allChanged();
            return Outcome.of(SupplyChange.note(closing == null ? "WHOLE" : String.valueOf(closing)));
        });
    }

    private void whole(Supply s) {
        if (s.getPhase() != Supply.Phase.CANCELLED) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
        if (s.getInputHash() != null && supplies.liveByInput(s.getInputHash()).isPresent()) {
            throw new DomainException.Conflict(SupplyError.DUPLICATE_INPUT);
        }
        if (boxes.own(s.getId()).isEmpty()) {                           // its goods went back to the supply they came from
            throw new DomainException.Conflict(SupplyError.NOTHING_LEFT);
        }
        numbers.take(s.getId(), documents.lockOf(s.getId()));
        batches.findForUpdate(s.getBatchId()).orElseThrow();
        store.restore(s.getBatchId(), s.getTransport().name(), s.isPreorderEnabled());
        s.expectedAgain();
    }

    private void part(Supply s, int closing) {
        if (!s.getPhase().expected() && s.getPhase() != Supply.Phase.RECEIVED) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
        givingUp.requireNoOpenBox(s.getId());
        SupplyDetails d = details(s);
        SupplyClosing c = d.closings().stream().filter(x -> x.id() == closing).findFirst().orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        if (!c.live()) {
            throw new DomainException.Conflict(SupplyError.ALREADY_RESOLVED);
        }
        batches.findForUpdate(s.getBatchId()).orElseThrow();
        Instant now = clock.instant();
        Map<Long, SupplyLine> own = boxes.own(s.getId()).stream().collect(Collectors.toMap(SupplyLine::getId, l -> l));
        if (!own.keySet().containsAll(c.units().keySet())) {
            throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);        // a line is in another supply since
        }
        // some may have come since, with the line in another supply for a while
        Map<Long, Integer> back = c.units().entrySet().stream().filter(u -> own.get(u.getKey()).getQtyClosed() > 0)
                .collect(Collectors.toMap(Map.Entry::getKey, u -> Math.min(u.getValue(), own.get(u.getKey()).getQtyClosed())));
        if (back.isEmpty()) {
            throw new DomainException.Conflict(SupplyError.ALREADY_RESOLVED);
        }
        back.forEach((line, units) -> own.get(line).unclosed(units, now));
        s.remembers(json.write(d.closings(d.closings().stream().map(x -> x.id() == closing ? x.undone(now) : x).toList())));
        regrouping.settle(s);
    }

    private SupplyDetails details(Supply s) {
        return json.read(s.getDetails(), SupplyDetails.class);
    }
}
