package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.app.AiPictures;
import com.maxsolch.shop.ai.domain.PicturePart;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.app.SupplyFiles.Uploaded;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.reading.Readings;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages.Picture;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The pictures of a supply: more of them, reading them again, choosing between two readings, looking at the original. */
@Service
public class SupplyDocuments {

    /** START — read again; APPLY and KEEP — which of two readings the supply stands on. */
    public enum ReadingAction { START, STOP, APPLY, KEEP }

    public record ReadingCommand(ReadingAction action, String documentId) {
    }

    /** A picture as it is shown: turned the right way up. */
    public record Original(byte[] bytes, String mime) {
    }

    private static final int LEAST_SIDE = 200;
    private static final int MOST_SIDE = 4000;

    private final SupplyCommands commands;
    private final SupplyDocumentRepository documents;
    private final SupplyFiles files;
    private final SupplyReading reading;
    private final SupplyReview review;
    private final SupplyAccess access;
    private final SupplyJson json;
    private final AiPictures pictures;
    private final CurrentActor actor;
    private final Clock clock;

    public SupplyDocuments(SupplyCommands commands, SupplyDocumentRepository documents, SupplyFiles files, SupplyReading reading, SupplyReview review,
                           SupplyAccess access, SupplyJson json, AiPictures pictures, CurrentActor actor, Clock clock) {
        this.commands = commands;
        this.documents = documents;
        this.files = files;
        this.reading = reading;
        this.review = review;
        this.access = access;
        this.json = json;
        this.pictures = pictures;
        this.actor = actor;
        this.clock = clock;
    }

    /** Pictures the supply has already are passed over: read twice they would double the goods. */
    public SupplyMutation add(long id, UUID key, Long version, List<Long> fileIds) {
        Command c = new Command(key, version, "ADD_PICTURES", fileIds);
        SupplyMutation done = commands.done(c, id);
        if (done != null) {
            return done;
        }
        Uploaded given = files.look(fileIds).without(prints(documents.findBySupplyIdOrderById(id)));
        SupplyPages pages = files.pages(given);
        return commands.run(id, c, s -> {
            access.requireDraft(s);
            // the version is the one the pictures were compared with only if nothing was added meanwhile
            if (pages.pages().isEmpty() || !java.util.Collections.disjoint(given.byPrint().keySet(), prints(documents.lockOf(id)))) {
                return Outcome.same("ALREADY_HERE");
            }
            files.keep(pages);
            reading.begin(s, documents.save(SupplyDocument.of(id, actor.userId(), SupplyDocument.State.READING, json.write(pages), clock.instant())));
            s.draftIs(Supply.Phase.READING);
            Outcome added = Outcome.of(SupplyChange.note(String.valueOf(pages.pages().size())));
            return given.byPrint().size() < fileIds.size() ? added.warning("SOME_ALREADY_HERE") : added;
        });
    }

    public SupplyMutation read(long id, UUID key, Long version, ReadingCommand c) {
        if (c.action() == null || c.documentId() == null || !c.documentId().matches("\\d{1,18}")) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return commands.run(id, new Command(key, version, "READING", c), s -> {
            access.requireDraft(s);
            SupplyDocument d = documents.lockOf(id).stream().filter(x -> x.getId() == Long.parseLong(c.documentId())).findFirst()
                    .orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
            switch (c.action()) {
                case START -> start(s, d);
                case STOP -> reading.stop(s, d);
                case APPLY, KEEP -> choose(s, d, c.action() == ReadingAction.APPLY);
            }
            return Outcome.of(SupplyChange.note(c.action().name()));
        });
    }

    private void start(Supply s, SupplyDocument d) {
        if (json.read(d.getFileManifest(), SupplyPages.class).pages().isEmpty()) {
            throw new DomainException.Conflict(SupplyError.NOTHING_TO_READ);
        }
        if (d.isReadingActive()) {
            throw new DomainException.Conflict(SupplyError.READING_RUNNING);
        }
        reading.begin(s, d);
    }

    private void choose(Supply s, SupplyDocument d, boolean apply) {
        Readings all = reading.readings(d);
        if (all.next() == null || !all.next().ended()) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
        d.read(json.write(apply ? all.accepted() : all.refused()), false, clock.instant());
        s.readingMoved();
        if (apply) {
            review.run(s, json.read(s.getDetails(), SupplyDetails.class));
        }
    }

    /** What we pay is printed on it. */
    public Original original(long id, long documentId, long fileId, int side) {
        access.requireFinance();
        SupplyDocument d = documents.findById(documentId).filter(x -> x.getSupplyId() == id)
                .orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        Picture p = json.read(d.getFileManifest(), SupplyPages.class).pages().stream().filter(x -> x.fileId() == fileId).findFirst()
                .orElseThrow(() -> new DomainException.NotFound(SupplyError.ORIGINAL_GONE));
        try {
            var part = pictures.cut(List.of(new PicturePart(fileId, "p" + fileId, p.turns(), PicturePart.Area.ALL)),
                    Math.clamp(side, LEAST_SIDE, MOST_SIDE)).getFirst();
            return new Original(part.data(), part.mediaType());
        } catch (DomainException e) {
            throw new DomainException.NotFound(SupplyError.ORIGINAL_GONE);
        }
    }

    private Set<String> prints(List<SupplyDocument> docs) {
        Set<String> out = new HashSet<>();
        docs.forEach(d -> json.read(d.getFileManifest(), SupplyPages.class).pages().forEach(p -> out.add(p.sha256())));
        return out;
    }
}
