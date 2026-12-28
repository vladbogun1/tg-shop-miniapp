package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.app.AiPictures;
import com.maxsolch.shop.ai.domain.ChatModel.ImagePart;
import com.maxsolch.shop.procurement.domain.SupplyOcr;
import com.maxsolch.shop.procurement.domain.evidence.OcrPage;
import com.maxsolch.shop.procurement.domain.reading.PageStrips.Strip;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The timer of the readings: every few seconds each document being read makes one step ({@link SupplyReading}), one
 * instance for the whole system. The recognizer is called here, between the transactions, one page of a document per
 * tick: a long invoice does not hold up the others. One that fails is left for the next tick, its deadline ends it.
 */
@Slf4j
@Component
public class SupplyReadingJobs {

    /** Small print of a phone screenshot survives at this size; a strip is at most twice as high as wide. */
    private static final int OCR_SIDE = 3200;

    private final SupplyDocumentRepository documents;
    private final SupplyReading reading;
    private final AiPictures pictures;
    private final SupplyOcr ocr;
    private final SupplyReadingEnd ended;

    public SupplyReadingJobs(SupplyDocumentRepository documents, SupplyReading reading, AiPictures pictures, SupplyOcr ocr,
                             SupplyReadingEnd ended) {
        this.documents = documents;
        this.reading = reading;
        this.pictures = pictures;
        this.ocr = ocr;
        this.ended = ended;
    }

    @SchedulerLock(name = "SupplyReadingJobs.tick", lockAtMostFor = "PT5M", lockAtLeastFor = "PT1S")
    @Scheduled(fixedDelayString = "${app.supply.tick:PT3S}", initialDelayString = "${app.supply.first-tick:PT20S}")
    public void tick() {
        for (Long id : documents.beingRead()) {
            try {
                if (reading.advance(id)) {
                    ended.take(id);
                } else {
                    recognize(id);
                }
            } catch (RuntimeException e) {
                log.warn("supply document {}: step of the reading failed", id, e);
            }
        }
    }

    void recognize(long documentId) {
        SupplyReading.ToRecognize due = reading.toRecognize(documentId);
        if (due.strips().isEmpty()) {
            return;
        }
        Strip s = due.strips().getFirst();
        reading.recognized(documentId, due.rev(), List.of(words(s)));
    }

    /** A picture that cannot be opened proves nothing, and the reading goes on without it. */
    private OcrPage words(Strip s) {
        try {
            ImagePart image = pictures.cut(SupplyReading.parts(List.of(s)), OCR_SIDE).getFirst();
            return ocr.recognize(s.pageId(), image.data(), image.mediaType());
        } catch (RuntimeException e) {
            log.warn("page {} is not recognized: {}", s.pageId(), e.toString());
            return new OcrPage(s.pageId(), List.of());
        }
    }
}
