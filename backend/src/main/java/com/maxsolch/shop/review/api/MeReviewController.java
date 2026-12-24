package com.maxsolch.shop.review.api;

import com.maxsolch.shop.review.app.ReviewDtos.AddPhotosRequest;
import com.maxsolch.shop.review.app.ReviewDtos.Bonus;
import com.maxsolch.shop.review.app.ReviewDtos.MyReview;
import com.maxsolch.shop.review.app.ReviewDtos.OrderReviews;
import com.maxsolch.shop.review.app.ReviewDtos.PendingLine;
import com.maxsolch.shop.review.app.ReviewDtos.Photo;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitOrderRequest;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitRequest;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitResult;
import com.maxsolch.shop.review.app.MyReviews;
import com.maxsolch.shop.review.app.OrderReviewing;
import com.maxsolch.shop.review.app.ReviewService;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.platform.web.UploadedFile;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/** The customer's reviews: what can be reviewed, writing one, my reviews and my bonus codes. */
@RestController
@RequestMapping("/api/me")
@Tag(name = "Me: reviews", description = "Customer reviews and personal bonus codes")
@SecurityRequirement(name = "bearer-jwt")
@PreAuthorize("hasRole('CUSTOMER')")
public class MeReviewController {

    private final ReviewService reviewService;
    private final MyReviews myReviews;
    private final OrderReviewing orderReviewing;
    private final CurrentActor actor;

    public MeReviewController(ReviewService reviewService, MyReviews myReviews, OrderReviewing orderReviewing,
                              CurrentActor actor) {
        this.reviewService = reviewService;
        this.myReviews = myReviews;
        this.orderReviewing = orderReviewing;
        this.actor = actor;
    }

    @GetMapping("/reviews/pending")
    @Operation(summary = "Lines of my delivered orders without a review (optionally of one order)")
    public List<PendingLine> pending(@RequestParam(required = false) String orderId) {
        return reviewService.pendingLines(actor.userId(), orderId);
    }

    @PostMapping("/reviews")
    @Operation(summary = "Review a line of my delivered order (or edit my review while it is PENDING)")
    public SubmitResult submit(@RequestBody SubmitRequest req) {
        return myReviews.submit(req);
    }

    @GetMapping("/reviews/orders")
    @Operation(summary = "My delivered orders with something left to review, with their promo code (optionally one order)")
    public List<OrderReviews> orders(@RequestParam(required = false) String orderId) {
        return orderReviewing.open(actor.userId(), orderId);
    }

    @PostMapping("/reviews/orders/{orderId}")
    @Operation(summary = "Send reviews of several products of my order together: all or none; answers with the order as it is now")
    public OrderReviews submitOrder(@PathVariable String orderId, @RequestBody SubmitOrderRequest req) {
        return myReviews.submitOrder(orderId, req.items());
    }

    @PostMapping("/reviews/uploads")
    @Operation(summary = "Upload a photo for my review (jpg, png, webp, heic); returns the id to send with the review")
    public Photo upload(@RequestParam("file") MultipartFile file) {
        return myReviews.uploadPhoto(UploadedFile.of(file));
    }

    @PostMapping("/reviews/{id}/photos")
    @Operation(summary = "Add uploaded photos to my review; an unused review bonus grows to the photo size")
    public SubmitResult addPhotos(@PathVariable long id, @RequestBody AddPhotosRequest req) {
        return myReviews.addPhotos(id, req.photoIds());
    }

    @GetMapping("/reviews")
    @Operation(summary = "My reviews with their status")
    public List<MyReview> mine() {
        return reviewService.myReviews(actor.userId());
    }

    @GetMapping("/bonuses")
    @Operation(summary = "My personal promo codes (review bonuses)")
    public List<Bonus> bonuses() {
        return reviewService.bonuses(actor.userId());
    }
}
