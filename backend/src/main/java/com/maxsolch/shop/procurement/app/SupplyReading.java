package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.app.AiDocumentReads;
import com.maxsolch.shop.ai.app.AiDocumentReads.Look;
import com.maxsolch.shop.ai.app.AiDocumentReads.Outcome;
import com.maxsolch.shop.ai.domain.AiError;
import com.maxsolch.shop.ai.domain.PicturePart;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyOcr;
import com.maxsolch.shop.procurement.domain.evidence.OcrPage;
import com.maxsolch.shop.procurement.domain.evidence.ReadingJson;
import com.maxsolch.shop.procurement.domain.evidence.Review;
import com.maxsolch.shop.procurement.domain.reading.PageStrips.Strip;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound.End;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound.Kind;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound.Pass;
import com.maxsolch.shop.procurement.domain.reading.Readings;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Moves the reading of a document ({@link ReadingRound}) by one step: takes the answers that came, starts what is due.
 * Always under the lock of the supply; the calls of the AI and of the recognizer happen elsewhere.
 */
@Slf4j
@Service
public class SupplyReading {

    /** Trying again does not help: a person stopped it, the pictures are gone, the money or the switch is off. */
    private static final Set<String> FINAL = Set.of(AiError.CANCELED.name(), AiError.FILES_GONE.name(), AiError.MONTH_LIMIT.name(),
            AiError.DAY_LIMIT.name(), AiError.DISABLED.name(), AiError.KEY_REJECTED.name(), AiError.JOB_CEILING.name());

    /** Pages for the recognizer. */
    public record ToRecognize(long rev, List<Strip> strips) {
        static final ToRecognize NOTHING = new ToRecognize(0, List.of());
    }

    private final SupplyRepository supplies;
    private final SupplyDocumentRepository documents;
    private final AiDocumentReads ai;
    private final SupplyOcr ocr;
    private final ReadingPrompts prompts;
    private final SupplyJson json;
    private final Clock clock;

    public SupplyReading(SupplyRepository supplies, SupplyDocumentRepository documents, AiDocumentReads ai, SupplyOcr ocr,
                         ReadingPrompts prompts, SupplyJson json, Clock clock) {
        this.supplies = supplies;
        this.documents = documents;
        this.ai = ai;
        this.ocr = ocr;
        this.prompts = prompts;
        this.json = json;
        this.clock = clock;
    }

    /** A new reading of all the pictures. The caller holds the lock of the supply; the timer does the rest. */
    @Transactional
    public void begin(Supply s, SupplyDocument d) {
        ReadingRound round = ReadingRound.start(d.nextReading(), json.read(d.getFileManifest(), SupplyPages.class), clock.instant());
        save(s, d, readings(d).with(round), round);
    }

    /** One step; true — the reading has ended and waits to be reviewed. */
    @Transactional
    public boolean advance(long documentId) {
        Held h = hold(documentId);
        if (h == null || h.round.ended()) {
            return h != null;
        }
        ReadingRound before = h.round;
        ReadingRound r = before.late(clock.instant()) ? stopAll(before, End.PARTLY, AiError.DEADLINE.name()) : step(h, before);
        if (r != before) {
            save(h.supply, h.document, h.readings.with(r), r);
        }
        return r.ended();
    }

    /** The review has taken the ended reading: the timer leaves the document alone. Returns what the document stands on now. */
    @Transactional
    public Readings taken(SupplyDocument d, boolean nothingToLose) {
        Readings all = readings(d);
        boolean at = nothingToLose && all.next() != null && all.current().blank();
        d.read(at ? json.write(all.accepted()) : d.getReadings(), false, clock.instant());
        return at ? all.accepted() : all;
    }

    /** A person does not want to wait: what was read stays. The caller holds the lock of the supply. */
    @Transactional
    public void stop(Supply s, SupplyDocument d) {
        Readings all = readings(d);
        ReadingRound r = all.latest();
        if (r != null && !r.ended()) {
            ReadingRound stopped = stopAll(r, End.STOPPED, AiError.CANCELED.name());
            save(s, d, all.with(stopped), stopped);
        }
    }

    @Transactional(readOnly = true)
    public ToRecognize toRecognize(long documentId) {
        ReadingRound r = ocr.on() ? documents.findById(documentId).map(d -> readings(d).latest()).orElse(null) : null;
        return r == null ? ToRecognize.NOTHING : new ToRecognize(r.rev(), r.toRecognize());
    }

    @Transactional
    public void recognized(long documentId, long rev, List<OcrPage> pages) {
        Held h = hold(documentId);
        if (h == null || h.round.rev() != rev || h.round.ended()) {
            return;
        }
        ReadingRound r = h.round;
        for (OcrPage p : pages) {
            r = r.recognized(p);
        }
        save(h.supply, h.document, h.readings.with(r), r);
    }

    Readings readings(SupplyDocument d) {
        return json.read(d.getReadings(), Readings.class);
    }

    private record Held(Supply supply, SupplyDocument document, Readings readings, ReadingRound round) {
    }

    private Held hold(long documentId) {
        Supply s = documents.supplyOf(documentId).flatMap(supplies::lockById).orElse(null);
        SupplyDocument d = s == null ? null
                : documents.lockOf(s.getId()).stream().filter(x -> x.getId() == documentId).findFirst().orElse(null);
        if (d == null || !d.isReadingActive()) {
            return null;
        }
        Readings all = readings(d);
        return all.latest() == null ? null : new Held(s, d, all, all.latest());
    }

    private ReadingRound step(Held h, ReadingRound from) {
        ReadingRound r = from;
        if (waiting(h, from)) {
            r = r.queued(clock.instant());
        }
        for (Pass p : r.open()) {
            r = p.jobId() == null ? start(h, r, p) : collect(h, r, p);
        }
        if (r.readersDone() && !r.looked() && (!ocr.on() || r.toRecognize().isEmpty())) {
            r = r.look(Review.doubts(r.pages(), ocr.abilities()));
        }
        return r.finishIfDone();
    }

    private boolean waiting(Held h, ReadingRound r) {
        List<Pass> open = r.open();
        return !open.isEmpty() && open.stream().allMatch(p -> p.jobId() != null && ai.outcome(p.jobId(), h.document.getOwnerId()).state() == AiDocumentReads.State.QUEUED);
    }

    private ReadingRound start(Held h, ReadingRound r, Pass p) {
        try {
            long job = ai.start(h.document.getOwnerId(), new Look(p.key(h.supply.getId(), h.document.getId(), r.rev()), parts(p.strips()),
                    p.kind() != Kind.A, prompts.of(p.kind(), p.strips()), prompts.version(p.kind())));
            return r.started(p, job);
        } catch (DomainException e) {
            log.info("supply {}: look {} not started: {}", h.supply.getId(), p.kind(), e.getCode());
            return r.failed(p, e.errorCode().name(), false);
        }
    }

    private ReadingRound collect(Held h, ReadingRound r, Pass p) {
        Outcome o = ai.outcome(p.jobId(), h.document.getOwnerId());
        return switch (o.state()) {
            case QUEUED, RUNNING -> r;
            case FAILED -> r.failed(p, o.reason(), !FINAL.contains(o.reason()));
            case DONE -> {
                try {
                    yield r.answered(p, json.reading(o.answer(), p.strips().stream().map(Strip::pageId).collect(Collectors.toSet())));
                } catch (ReadingJson.Unusable e) {
                    log.info("supply {}: answer of look {} is unusable: {}", h.supply.getId(), p.kind(), e.getMessage());
                    yield r.failed(p, "UNUSABLE", true);
                }
            }
        };
    }

    private ReadingRound stopAll(ReadingRound r, End how, String why) {
        r.open().stream().filter(p -> p.jobId() != null).forEach(p -> ai.cancel(p.jobId()));
        return r.giveUp(how, why);
    }

    static List<PicturePart> parts(List<Strip> strips) {
        return strips.stream().map(s -> new PicturePart(s.fileId(), s.pageId(), s.turns(),
                new PicturePart.Area(0, s.top(), PicturePart.Area.WHOLE, s.bottom()))).toList();
    }

    /** Still active when it has ended: the review takes it at the next step, also after a restart in between. */
    private void save(Supply s, SupplyDocument d, Readings all, ReadingRound now) {
        d.read(json.write(all), true, clock.instant());
        s.readingMoved();
        log.debug("supply {}: reading {} moved", s.getId(), now.rev());
    }
}
