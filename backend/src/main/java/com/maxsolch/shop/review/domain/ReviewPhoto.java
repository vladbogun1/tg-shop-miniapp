package com.maxsolch.shop.review.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * A customer's photo (V106). It is uploaded before the review is sent, so it lives unattached ({@code review_id} null)
 * until the review takes it; one that nobody took is swept with its file.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "review_photos")
public class ReviewPhoto {

    /** Photos one review may carry. */
    public static final int MAX_PER_REVIEW = 5;
    /**
     * Uploaded but not yet attached photos one customer may hold: a brake on using the shop as file storage, with room
     * for an order of ten products reviewed at once.
     */
    public static final int MAX_UNATTACHED = 50;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "review_id")
    private Long reviewId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "object_key", nullable = false)
    private String objectKey;

    /** Order of the photos in the review, from 0. */
    @Column(name = "position", nullable = false)
    private int position;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static ReviewPhoto uploaded(long userId, String objectKey, Instant now) {
        ReviewPhoto p = new ReviewPhoto();
        p.userId = userId;
        p.objectKey = objectKey;
        p.createdAt = now;
        return p;
    }
}
