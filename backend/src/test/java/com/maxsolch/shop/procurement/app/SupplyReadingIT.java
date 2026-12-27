package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.app.AiDocumentReads;
import com.maxsolch.shop.ai.app.AiDocumentReads.Look;
import com.maxsolch.shop.ai.app.AiDocumentReads.Outcome;
import com.maxsolch.shop.ai.app.AiDocumentReads.State;
import com.maxsolch.shop.ai.domain.AiError;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound.End;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages.Picture;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The reading of a supply on a real database; the answers of the AI are written by hand. */
class SupplyReadingIT extends AbstractMysqlIT {

    @Autowired
    SupplyReading reading;
    @Autowired
    SupplyRepository supplies;
    @Autowired
    SupplyDocumentRepository documents;
    @Autowired
    SupplyJson json;
    @Autowired
    TransactionTemplate tx;
    @MockitoBean
    AiDocumentReads ai;

    private final List<Look> looks = new ArrayList<>();
    private final Map<Long, Outcome> outcomes = new HashMap<>();
    private long supplyId;
    private long documentId;

    @BeforeEach
    void setUp() {
        when(ai.start(anyLong(), any())).thenAnswer(c -> {
            looks.add(c.getArgument(1));
            return (long) looks.size();
        });
        when(ai.outcome(anyLong(), anyLong())).thenAnswer(c -> outcomes.getOrDefault(c.<Long>getArgument(0), new Outcome(State.RUNNING, null, null, null)));
        tx.executeWithoutResult(t -> {
            Supply s = supplies.save(Supply.open(7, "it", null, Supply.Phase.READING, "{\"schemaVersion\":1}", Instant.now()));
            String files = json.write(SupplyPages.of(List.of(new Picture(31, "a", null, 1170, 2532, 0))));
            SupplyDocument d = documents.save(SupplyDocument.of(s.getId(), 7, SupplyDocument.State.READING, files, Instant.now()));
            reading.begin(s, d);
            supplyId = s.getId();
            documentId = d.getId();
        });
    }

    private static Outcome answer(String page, String qty) {
        return new Outcome(State.DONE, """
                ```json
                {"pages": [{"pageId": "%s", "visibleItemCount": 1, "blocks": [{"kind": "ITEM", "raw": "x", "bbox": [0, 100, 1000, 200],
                  "title": "ATTACK SHARK X11", "variant": "white", "qty": "%s", "unitPrice": "100.00", "currency": "CNY"}], "unresolved": []}]}
                ```""".formatted(page, qty), null, null);
    }

    private ReadingRound round() {
        return reading.readings(documents.findById(documentId).orElseThrow()).latest();
    }

    @Test
    void twoReadersThenACloserLookAtWhatTheyDisagreeAbout() {
        assertThat(documents.beingRead()).contains(documentId);
        assertThat(reading.advance(documentId)).isFalse();
        assertThat(looks).extracting(Look::key).containsExactly("s" + supplyId + "-d" + documentId + "-r1-a-1", "s" + supplyId + "-d" + documentId + "-r1-b-1");
        assertThat(looks).extracting(Look::thorough).containsExactly(false, true);
        assertThat(looks.getFirst().prompt()).contains("1. p31").doesNotContain("увеличенный фрагмент");
        long moved = supplies.findById(supplyId).orElseThrow().getReadRev();

        assertThat(reading.advance(documentId)).isFalse();
        assertThat(supplies.findById(supplyId).orElseThrow().getReadRev()).as("nothing new to show").isEqualTo(moved);

        outcomes.put(1L, answer("p31", "1"));
        outcomes.put(2L, answer("p31", "7"));
        reading.advance(documentId);
        reading.advance(documentId);
        assertThat(looks).hasSize(3);
        assertThat(looks.get(2).prompt()).startsWith("Прочитай только предоставленный увеличенный фрагмент");
        assertThat(looks.get(2).parts().getFirst().pageId()).isEqualTo("p31t1");

        outcomes.put(3L, answer("p31t1", "1"));
        assertThat(reading.advance(documentId)).isTrue();
        assertThat(round().end()).isEqualTo(End.FULL);
        assertThat(round().closer()).hasSize(1);
        assertThat(reading.advance(documentId)).as("asked again after a restart").isTrue();
    }

    @Test
    void anAnswerAboutOtherPagesIsAskedForOnceMore() {
        reading.advance(documentId);
        outcomes.put(1L, answer("p99", "1"));
        reading.advance(documentId);
        reading.advance(documentId);
        assertThat(looks).extracting(Look::key).last().asString().endsWith("-a-1x2");
    }

    @Test
    void aRefusalOfTheAiEndsTheReadingAndLeavesEverythingToAPerson() {
        when(ai.start(anyLong(), any())).thenThrow(new DomainException.Conflict(AiError.DISABLED));
        assertThat(reading.advance(documentId)).isTrue();
        assertThat(round().end()).isEqualTo(End.PARTLY);
        assertThat(round().passes()).extracting(ReadingRound.Pass::reason).containsOnly("DISABLED");
    }

    @Test
    void aStopKeepsWhatWasReadAndCancelsTheRest() {
        reading.advance(documentId);
        outcomes.put(1L, answer("p31", "1"));
        reading.advance(documentId);
        tx.executeWithoutResult(t -> reading.stop(supplies.lockById(supplyId).orElseThrow(), documents.findById(documentId).orElseThrow()));

        verify(ai).cancel(2L);
        assertThat(round().end()).isEqualTo(End.STOPPED);
        assertThat(round().pages().getFirst().a().blocks()).hasSize(1);
    }
}
