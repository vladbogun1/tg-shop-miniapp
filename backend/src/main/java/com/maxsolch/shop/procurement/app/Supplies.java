package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.app.SupplyEdits.NewLine;
import com.maxsolch.shop.procurement.app.SupplyFiles.Uploaded;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyStep;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/** A supply begins — from pictures or from a line typed by hand — and goes to the bin and back while it is a draft. */
@Service
public class Supplies {

    static final Duration IN_BIN = Duration.ofDays(30);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM");

    private final SupplyCommands commands;
    private final SupplyRepository supplies;
    private final SupplyDocumentRepository documents;
    private final SupplyFiles files;
    private final SupplyReading reading;
    private final SupplyReview review;
    private final SupplyEdits edits;
    private final SupplyAccess access;
    private final SupplyJson json;
    private final CurrentActor actor;
    private final Clock clock;
    private final ShopZone zone;

    public Supplies(SupplyCommands commands, SupplyRepository supplies, SupplyDocumentRepository documents, SupplyFiles files, SupplyReading reading,
                    SupplyReview review, SupplyEdits edits, SupplyAccess access, SupplyJson json, CurrentActor actor, Clock clock, ShopZone zone) {
        this.commands = commands;
        this.supplies = supplies;
        this.documents = documents;
        this.files = files;
        this.reading = reading;
        this.review = review;
        this.edits = edits;
        this.access = access;
        this.json = json;
        this.actor = actor;
        this.clock = clock;
        this.zone = zone;
    }

    /** The very same pictures lead to the supply they are already in, instead of a second one. */
    public SupplyMutation fromPictures(UUID key, List<Long> fileIds) {
        Command c = new Command(key, null, "CREATE", fileIds);
        SupplyMutation done = commands.done(c, null);
        if (done != null) {
            return done;
        }
        Uploaded given = files.look(fileIds);
        byte[] input = given.inputHash();
        Supply same = supplies.liveByInput(input).orElse(null);
        if (same != null) {
            SupplyDetails d = json.read(same.getDetails(), SupplyDetails.class);
            return new SupplyMutation(String.valueOf(same.getId()), same.getVersion(), false, SupplyStep.of(same.getPhase(), d.blockers()),
                    List.of("SAME_PICTURES"));
        }
        SupplyPages pages = files.pages(given);
        return commands.create(c, () -> {
            Supply s = open(input, Supply.Phase.READING);
            files.keep(pages);
            reading.begin(s, documents.save(SupplyDocument.of(s.getId(), actor.userId(), SupplyDocument.State.READING, json.write(pages), clock.instant())));
            return s;
        });
    }

    public SupplyMutation byHand(UUID key, NewLine first) {
        return commands.create(new Command(key, null, "CREATE", first), () -> {
            Supply s = open(null, Supply.Phase.REVIEW);
            edits.add(s, first, key);
            return s;
        });
    }

    public SupplyMutation delete(long id, UUID key, Long version) {
        return commands.run(id, new Command(key, version, "DELETE", null), s -> {
            access.requireDraft(s);
            Instant now = clock.instant();
            for (SupplyDocument d : documents.lockOf(id)) {
                reading.stop(s, d);
                reading.taken(d, false);
                d.orderLive(false);
                files.release(json.read(d.getFileManifest(), SupplyPages.class));
            }
            s.delete(now);
            return Outcome.of(SupplyChange.note(s.getTitle()));
        });
    }

    public SupplyMutation restore(long id, UUID key, Long version) {
        return commands.onDeleted(id, new Command(key, version, "RESTORE", null), s -> {
            access.requireChange(s);
            if (s.getDeletedAt().plus(IN_BIN).isBefore(clock.instant())) {
                throw new DomainException.Conflict(SupplyError.RESTORE_EXPIRED);
            }
            if (s.getInputHash() != null && supplies.liveByInput(s.getInputHash()).isPresent()) {
                throw new DomainException.Conflict(SupplyError.DUPLICATE_INPUT);
            }
            s.restore();
            documents.lockOf(id).forEach(d -> files.keep(json.read(d.getFileManifest(), SupplyPages.class)));
            review.run(s, json.read(s.getDetails(), SupplyDetails.class));
            return Outcome.of(SupplyChange.note(s.getTitle()));
        });
    }

    private Supply open(byte[] input, Supply.Phase phase) {
        return supplies.save(Supply.open(actor.userId(), title(zone.today(clock)), input, phase, json.write(SupplyDetails.EMPTY),
                clock.instant()));
    }

    /** Until the seller is read or a person names it. */
    static String title(java.time.LocalDate day) {
        return "Поставка от " + day.format(DAY);
    }
}
