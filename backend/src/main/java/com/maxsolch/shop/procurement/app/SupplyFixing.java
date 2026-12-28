package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.NewCardLock;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.jobs.DbLocks;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.BatchQueue;
import com.maxsolch.shop.procurement.domain.Lines;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.SupplyBatchStore;
import com.maxsolch.shop.procurement.infra.SupplyBatchStore.Head;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.settings.app.SettingsService;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * «Зафиксировать закупку»: the checked order becomes what the shop expects, its new goods become hidden cards without a unit. The
 * check is run once more on the shop as it is now; when that shows something the person has not seen, nothing is fixed and the
 * supply comes back to the check with it. «Вернуть на проверку» works while nothing stands on the order.
 */
@Service
public class SupplyFixing {

    static final String CATALOG_CHANGED = "CATALOG_CHANGED";
    private static final int REASON_MAX = 500;

    private final SupplyCommands commands;
    private final SupplyAccess access;
    private final SupplyReview review;
    private final SupplyNewCards newCards;
    private final SupplyProjection projection;
    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final SupplyBatchStore batches;
    private final SupplyBoxes boxes;
    private final BatchQueue queue;
    private final NewCardLock lock;
    private final SettingsService settings;
    private final SiteRevalidator site;
    private final CurrentActor actor;
    private final AdminDirectory admins;
    private final SupplyJson json;
    private final Clock clock;

    public SupplyFixing(SupplyCommands commands, SupplyAccess access, SupplyReview review, SupplyNewCards newCards, SupplyProjection projection,
                        SupplyDocumentRepository documents, SupplyLineRepository lines, SupplyBatchStore batches, SupplyBoxes boxes, BatchQueue queue, NewCardLock lock,
                        SettingsService settings, SiteRevalidator site, CurrentActor actor, AdminDirectory admins, SupplyJson json, Clock clock) {
        this.commands = commands;
        this.access = access;
        this.review = review;
        this.newCards = newCards;
        this.projection = projection;
        this.documents = documents;
        this.lines = lines;
        this.batches = batches;
        this.boxes = boxes;
        this.queue = queue;
        this.lock = lock;
        this.settings = settings;
        this.site = site;
        this.actor = actor;
        this.admins = admins;
        this.json = json;
        this.clock = clock;
    }

    public SupplyMutation fix(long id, UUID key, Long version) {
        return fix(id, key, version, false);
    }

    /** @param startBox the goods are already here: the count begins at once, «Пересчитать коробку» */
    public SupplyMutation fix(long id, UUID key, Long version, boolean startBox) {
        try (DbLocks.Held held = lock.take()) {
            return commands.run(id, new Command(key, version, "FIX", startBox ? "BOX" : null), s -> {
                Outcome o = fix(s);
                if (startBox && s.getPhase() == Supply.Phase.FIXED) {
                    boxes.open(s, null);
                }
                return o;
            });
        }
    }

    private Outcome fix(Supply s) {
        access.requireDraft(s);
        List<SupplyDocument> docs = documents.lockOf(s.getId());
        if (s.getPhase() == Supply.Phase.READING || docs.stream().anyMatch(SupplyDocument::isReadingActive)) {
            throw new DomainException.Conflict(SupplyError.READING_RUNNING);
        }
        SupplyDetails before = details(s);
        Map<Long, String> seen = shown(s);
        review.run(s, before);
        SupplyDetails now = details(s);
        if (!before.blockers().isEmpty() && !now.blockers().isEmpty()) {
            throw new DomainException.Conflict(SupplyError.OPEN_QUESTIONS).withDetails(Map.of("blockers", now.blockers()));
        }
        if (!now.blockers().isEmpty() || !shown(s).equals(seen)) {
            return Outcome.of(SupplyChange.note(CATALOG_CHANGED)).warning(CATALOG_CHANGED);
        }
        List<SupplyLine> own = own(s);
        SupplyDetails made = newCards.make(now, own, actor.userId());
        requireWhole(own);
        projection.headline(s, made, null, s.getSupplierId());
        Instant at = clock.instant();
        docs.forEach(d -> d.fixed(at));
        s.fixed(openBatch(s, at));
        site.allChanged();
        return Outcome.of(SupplyChange.note(s.getTitle()));
    }

    /** Back to the check: the cards made for the supply stay in the shop, hidden, and the lines stay on them. */
    public SupplyMutation reopen(long id, UUID key, Long version, String reason) {
        String why = reason == null ? "" : reason.strip();
        if (why.isEmpty() || why.length() > REASON_MAX) {
            throw new DomainException.BadRequest(SupplyError.REASON_REQUIRED);
        }
        return commands.run(id, new Command(key, version, "REOPEN", why), s -> {
            access.requireChange(s);
            SupplyDetails d = details(s);
            switch (s.getPhase()) {
                case FIXED -> {
                    if (Boolean.TRUE.equals(d.legacy()) || batches.used(id, s.getBatchId()) || awaited(s)) {
                        throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
                    }
                }
                case PARTIAL, RECEIVED -> throw new DomainException.Conflict(SupplyError.HAS_DEPENDENCIES);
                default -> throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
            }
            batches.cancel(s.getBatchId(), why, clock.instant());
            s.reopened();
            review.run(s, d);
            site.allChanged();
            return Outcome.of(SupplyChange.note(s.getTitle())).because(why);
        });
    }

    private long openBatch(Supply s, Instant now) {
        Long before = s.getBatchId();
        Head h = new Head(before == null ? s.getId() : before, s.getTitle(), s.getSupplierId(), s.getTransport().name(), s.isPreorderEnabled(),
                settings.getInt(ProcurementSettings.PREORDER_HOLD_HOURS), admins.displayName(actor.userId()).orElse(null));
        if (before == null) {
            return batches.open(h, now);
        }
        batches.reopen(h);
        return before;
    }

    /** People ordered these goods in advance because the supply promised them. */
    private boolean awaited(Supply s) {
        if (!s.isPreorderEnabled()) {
            return false;
        }
        Map<String, long[]> waiting = queue.waitingByLine();
        return own(s).stream().anyMatch(l -> l.getProductId() != null && waiting.containsKey(Lines.key(l.getProductId(), l.getVariantId())));
    }

    /** What the person agreed to: the card, the number and the cost of every line. */
    private Map<Long, String> shown(Supply s) {
        return own(s).stream().collect(Collectors.toMap(SupplyLine::getId, l -> l.getState() + "|" + l.getLink() + "|" + l.product() + "|" + l.variant()
                + "|" + l.getQtyOrdered() + "|" + l.getNetUahMinor()));
    }

    /** The review lets nothing incomplete through; what is written off the shelf later must not depend on that. */
    private static void requireWhole(List<SupplyLine> own) {
        List<SupplyLine> goods = own.stream().filter(l -> l.getState() == SupplyLine.State.ACTIVE).toList();
        if (goods.isEmpty() || goods.stream().anyMatch(l -> l.getProductId() == null || l.getQtyOrdered() == null || l.getNetUahMinor() == null)) {
            throw new DomainException.Conflict(SupplyError.OPEN_QUESTIONS);
        }
    }

    private List<SupplyLine> own(Supply s) {
        return lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(s.getId());
    }

    private SupplyDetails details(Supply s) {
        return json.read(s.getDetails(), SupplyDetails.class);
    }
}
