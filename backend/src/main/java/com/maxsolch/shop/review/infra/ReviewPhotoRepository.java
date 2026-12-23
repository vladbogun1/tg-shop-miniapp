package com.maxsolch.shop.review.infra;

import com.maxsolch.shop.review.domain.ReviewPhoto;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ReviewPhotoRepository extends JpaRepository<ReviewPhoto, Long> {

    List<ReviewPhoto> findByReviewIdInOrderByPositionAscIdAsc(Collection<Long> reviewIds);

    Optional<ReviewPhoto> findByIdAndReviewId(Long id, Long reviewId);

    long countByReviewId(Long reviewId);

    long countByUserIdAndReviewIdIsNull(Long userId);

    /** Rows {@code [orderId, count]}: published reviews with at least one photo, for the orders that have any. */
    @Query("select r.orderId, count(r) from ProductReview r where r.orderId in :orderIds "
            + "and r.status = com.maxsolch.shop.review.domain.ReviewStatus.PUBLISHED "
            + "and exists (select 1 from ReviewPhoto p where p.reviewId = r.id) group by r.orderId")
    List<Object[]> publishedWithPhoto(@Param("orderIds") Collection<byte[]> orderIds);

    /**
     * Gives an uploaded photo to a review. The condition is the check: 0 rows = somebody else's photo, one already
     * taken by a review, or one swept meanwhile.
     */
    @Modifying(flushAutomatically = true)
    @Query("update ReviewPhoto p set p.reviewId = :reviewId, p.position = :position "
            + "where p.id = :id and p.userId = :userId and p.reviewId is null")
    int attach(@Param("id") long id, @Param("userId") long userId, @Param("reviewId") long reviewId,
               @Param("position") int position);

    /** Photos no review took, oldest first. */
    List<ReviewPhoto> findByReviewIdIsNullAndCreatedAtBeforeOrderByIdAsc(Instant before, Pageable page);

    /** Deletes the photo only while it is still unattached: a review may take it at the same moment. */
    @Modifying
    @Query("delete from ReviewPhoto p where p.id = :id and p.reviewId is null")
    int deleteUnattached(@Param("id") long id);
}
