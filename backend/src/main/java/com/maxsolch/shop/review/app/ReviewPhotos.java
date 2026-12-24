package com.maxsolch.shop.review.app;

import com.maxsolch.shop.media.app.CustomerPhotos;
import com.maxsolch.shop.order.app.OrderLines;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.tx.OnCommitted;
import com.maxsolch.shop.platform.web.UploadedFile;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.review.app.ReviewDtos.Photo;
import com.maxsolch.shop.review.domain.ReviewError;
import com.maxsolch.shop.review.domain.ReviewEvents;
import com.maxsolch.shop.review.domain.ReviewPhoto;
import com.maxsolch.shop.review.domain.ReviewRules;
import com.maxsolch.shop.review.infra.ReviewPhotoRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * The photos of the reviews, from the upload to the deleted file. Everybody else asks for the photos of a review and
 * never sees that a photo exists before its review does, nor where the files are.
 */
@Component
public class ReviewPhotos {

    private final ReviewPhotoRepository photos;
    private final OrderLines orderLines;
    private final CustomerPhotos files;
    private final DomainEvents events;
    private final Clock clock;

    public ReviewPhotos(ReviewPhotoRepository photos, OrderLines orderLines, CustomerPhotos files, DomainEvents events,
                        Clock clock) {
        this.photos = photos;
        this.orderLines = orderLines;
        this.files = files;
        this.events = events;
        this.clock = clock;
    }

    /** Stores a photo for a review the customer is writing. Not transactional: it waits for the storage and imgproxy. */
    public Photo upload(long userId, UploadedFile file) {
        if (photos.countByUserIdAndReviewIdIsNull(userId) >= ReviewPhoto.MAX_UNATTACHED) {
            throw new DomainException.BadRequest(ReviewError.TOO_MANY_UPLOADS);
        }
        String key = files.storeForReview(file);
        try {
            return toDto(photos.save(ReviewPhoto.uploaded(userId, key, clock.instant())));
        } catch (RuntimeException e) {
            files.delete(key);
            throw e;
        }
    }

    /**
     * Adds uploaded photos to the author's review, after the ones it has. All or nothing: a photo that is not theirs
     * or is taken already fails the whole transaction. The caller holds the lock of the review row
     * and reads committed data, so photos added a moment ago are counted.
     *
     * @return how many were added
     */
    int attach(long reviewId, long userId, List<Long> photoIds) {
        List<Long> ids = photoIds == null ? List.of()
                : List.copyOf(new LinkedHashSet<>(photoIds.stream().filter(Objects::nonNull).toList()));
        if (ids.isEmpty()) {
            return 0;
        }
        int position = (int) photos.countByReviewId(reviewId);
        if (position + ids.size() > ReviewPhoto.MAX_PER_REVIEW) {
            throw new DomainException.BadRequest(ReviewError.TOO_MANY_PHOTOS, ReviewPhoto.MAX_PER_REVIEW);
        }
        for (Long id : ids) {
            if (photos.attach(id, userId, reviewId, position++) == 0) {
                throw new DomainException.BadRequest(ReviewError.PHOTO_NOT_FOUND);
            }
        }
        return ids.size();
    }

    /**
     * How many products of each order (by UUID string) are reviewed with a photo; an order without any is not in the
     * map. A product sent back does not count: it must not make the promo code bigger.
     */
    Map<String, Long> publishedWithPhoto(Collection<byte[]> orderIds) {
        List<Long> reviewed = photos.linesPublishedWithPhoto(orderIds);
        return reviewed.isEmpty() ? Map.of() : orderLines.findAll(reviewed).stream().filter(ReviewRules::earnsBonus)
                .collect(Collectors.groupingBy(i -> UuidUtil.toString(i.getOrder().getId()), Collectors.counting()));
    }

    List<Photo> of(long reviewId) {
        return of(List.of(reviewId)).getOrDefault(reviewId, List.of());
    }

    /** Photos of several reviews at once; a review without photos is not in the map. */
    Map<Long, List<Photo>> of(Collection<Long> reviewIds) {
        if (reviewIds.isEmpty()) {
            return Map.of();
        }
        return photos.findByReviewIdInOrderByPositionAscIdAsc(reviewIds).stream().collect(Collectors.groupingBy(
                ReviewPhoto::getReviewId, Collectors.mapping(ReviewPhotos::toDto, Collectors.toList())));
    }

    /** Takes one photo off a review; the file goes after the commit. */
    void remove(long reviewId, long photoId) {
        ReviewPhoto photo = photos.findByIdAndReviewId(photoId, reviewId)
                .orElseThrow(() -> new DomainException.NotFound(ReviewError.PHOTO_NOT_FOUND));
        delete(List.of(photo));
    }

    /** The review is being deleted: its photos go with it. */
    void removeAll(long reviewId) {
        delete(photos.findByReviewIdInOrderByPositionAscIdAsc(List.of(reviewId)));
    }

    private void delete(List<ReviewPhoto> gone) {
        if (gone.isEmpty()) {
            return;
        }
        photos.deleteAll(gone);
        photos.flush();
        events.publish(new ReviewEvents.PhotosDeleted(gone.stream().map(ReviewPhoto::getObjectKey).toList()));
    }

    @OnCommitted
    public void on(ReviewEvents.PhotosDeleted e) {
        e.objectKeys().forEach(files::delete);
    }

    /**
     * Deletes photos no review took, uploaded before {@code before}, at most {@code limit}. The files go after the
     * commit: a file without a row is only lost space, a row without a file is a broken picture.
     *
     * @return how many were deleted
     */
    @Transactional
    public int deleteAbandoned(Instant before, int limit) {
        List<String> deleted = new ArrayList<>();
        for (ReviewPhoto p : photos.findByReviewIdIsNullAndCreatedAtBeforeOrderByIdAsc(before, PageRequest.of(0, limit))) {
            if (photos.deleteUnattached(p.getId()) == 1) {
                deleted.add(p.getObjectKey());
            }
        }
        if (!deleted.isEmpty()) {
            events.publish(new ReviewEvents.PhotosDeleted(deleted));
        }
        return deleted.size();
    }

    private static Photo toDto(ReviewPhoto p) {
        return new Photo(p.getId(), p.getObjectKey());
    }
}
