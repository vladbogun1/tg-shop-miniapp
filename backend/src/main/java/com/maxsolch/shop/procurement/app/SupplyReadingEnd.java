package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.reading.Readings;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import org.springframework.stereotype.Component;

/**
 * What follows an ended reading. The first one of the pictures goes to the review at once; a repeated one waits for a person to
 * compare it with what the supply stands on.
 */
@Component
class SupplyReadingEnd {

    private final SupplyCommands commands;
    private final SupplyDocumentRepository documents;
    private final SupplyReading reading;
    private final SupplyReview review;
    private final SupplyJson json;

    SupplyReadingEnd(SupplyCommands commands, SupplyDocumentRepository documents, SupplyReading reading, SupplyReview review, SupplyJson json) {
        this.commands = commands;
        this.documents = documents;
        this.reading = reading;
        this.review = review;
        this.json = json;
    }

    void take(long documentId) {
        SupplyDocument seen = documents.findById(documentId).orElse(null);
        if (seen == null || !seen.isReadingActive()) {
            return;
        }
        commands.system(seen.getSupplyId(), "read:" + documentId + ":" + seen.getReadingRev(), "READ", s -> {
            SupplyDocument d = documents.lockOf(s.getId()).stream().filter(x -> x.getId() == documentId).findFirst().orElseThrow();
            if (d.getReadingRev() != seen.getReadingRev()) {
                return new Outcome(null, null, java.util.List.of());      // read again meanwhile: that reading is not over
            }
            reading.taken(d);
            Readings all = reading.readings(d);
            boolean compare = all.next() != null;
            if (!compare && s.getPhase().draft()) {
                review.run(s, json.read(s.getDetails(), SupplyDetails.class));
            }
            return Outcome.of(SupplyChange.note(compare ? "COMPARE" : all.current().end().name()));
        });
    }
}
