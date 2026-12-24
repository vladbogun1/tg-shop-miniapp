package com.maxsolch.shop.review.app;

import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Deletes photos that were uploaded but never became part of a review (the form was closed, the review was deleted
 * past the application). A day is kept: a customer may come back to a form left open.
 */
@Slf4j
@Component
public class ReviewPhotoCleanupJob {

    static final Duration KEEP = Duration.ofDays(1);
    static final int BATCH = 200;

    private final ReviewPhotos photos;
    private final Clock clock;

    public ReviewPhotoCleanupJob(ReviewPhotos photos, Clock clock) {
        this.photos = photos;
        this.clock = clock;
    }

    @SchedulerLock(name = "ReviewPhotoCleanupJob.run", lockAtMostFor = "PT15M", lockAtLeastFor = "PT5S")
    @Scheduled(fixedDelayString = "${app.reviews.photo-cleanup-ms:3600000}", initialDelay = 540_000)
    public void run() {
        try {
            int deleted = photos.deleteAbandoned(clock.instant().minus(KEEP), BATCH);
            if (deleted > 0) {
                log.info("Deleted {} review photo(s) no review took", deleted);
            }
        } catch (RuntimeException e) {
            log.warn("Review photo cleanup failed: {}", e.toString());
        }
    }
}
