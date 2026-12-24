package com.maxsolch.shop.review.infra;

import com.maxsolch.shop.review.domain.ProductReview;
import com.maxsolch.shop.review.domain.ReviewStatus;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ProductReviewRepository extends JpaRepository<ProductReview, Long>, JpaSpecificationExecutor<ProductReview> {

    /** Locked: photos are added one request at a time, or two could pass the limit together. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ProductReview r where r.id = :id")
    Optional<ProductReview> findByIdForUpdate(@Param("id") long id);

    Optional<ProductReview> findByOrderItemId(Long orderItemId);

    List<ProductReview> findByOrderItemIdIn(Collection<Long> orderItemIds);

    /** Read without loading the review: whoever locks it next must see it fresh. */
    @Query("select r.orderId from ProductReview r where r.id = :id")
    Optional<byte[]> orderIdOf(@Param("id") long id);

    List<ProductReview> findByUserIdOrderByCreatedAtDesc(Long userId);

    /** Reviews of other orders written by the customer since {@code since} — the {@code reviews.maxPerDay} limit. */
    long countByUserIdAndCreatedAtAfterAndOrderIdNot(Long userId, Instant since, byte[] orderId);

    /** Lines of these orders that already have a review (any status). */
    @Query("select r.orderItemId from ProductReview r where r.orderItemId in :itemIds")
    List<Long> reviewedItemIds(@Param("itemIds") Collection<Long> itemIds);

    Page<ProductReview> findByProductIdAndStatus(byte[] productId, ReviewStatus status, Pageable pageable);

    Page<ProductReview> findByProductId(byte[] productId, Pageable pageable);

    Page<ProductReview> findByStatus(ReviewStatus status, Pageable pageable);

    /** {@code [rating, count]} of the published reviews of a product. */
    @Query("select r.rating, count(r) from ProductReview r "
            + "where r.productId = :productId and r.status = com.maxsolch.shop.review.domain.ReviewStatus.PUBLISHED "
            + "group by r.rating")
    List<Object[]> distribution(@Param("productId") byte[] productId);

    long countByStatus(ReviewStatus status);

    /** Tab counters of «Отзывы» opened for one product ({@code /reviews?productId=…}). */
    long countByProductIdAndStatus(byte[] productId, ReviewStatus status);
}
