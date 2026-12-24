package com.maxsolch.shop.review.app;

import com.maxsolch.shop.catalog.app.ProductBriefs;
import com.maxsolch.shop.catalog.domain.ProductBrief;
import com.maxsolch.shop.order.app.OrderLookup;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.review.app.ReviewDtos.Bonus;
import com.maxsolch.shop.review.app.ReviewDtos.MyReview;
import com.maxsolch.shop.review.app.ReviewDtos.OrderBonus;
import com.maxsolch.shop.review.app.ReviewDtos.OrderReviewLine;
import com.maxsolch.shop.review.app.ReviewDtos.OrderReviews;
import com.maxsolch.shop.review.app.ReviewDtos.SubmitRequest;
import com.maxsolch.shop.review.domain.ProductReview;
import com.maxsolch.shop.review.domain.ReviewError;
import com.maxsolch.shop.review.domain.ReviewRules;
import com.maxsolch.shop.review.domain.ReviewStatus;
import com.maxsolch.shop.review.infra.ProductReviewRepository;
import com.maxsolch.shop.settings.app.SettingsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Reviewing a delivered order as a whole: what in it is reviewed, what its promo code is and can grow to, and sending
 * reviews of any of its products together. All of them are saved or none, and the customer gets one message about the
 * code they add up to.
 */
@Service
public class OrderReviewing {

    /** What was sent: the reviews, the code if it was issued or grew, and the order as it is now. */
    record Sent(List<MyReview> reviews, Bonus earned, OrderReviews order) {
    }

    private final OrderLookup orders;
    private final ProductReviewRepository reviews;
    private final ProductBriefs briefs;
    private final ReviewWriter writer;
    private final ReviewPhotos photos;
    private final ReviewPublishing publishing;
    private final ReviewBonus bonus;
    private final ReviewMapper mapper;
    private final SettingsService settings;

    OrderReviewing(OrderLookup orders, ProductReviewRepository reviews, ProductBriefs briefs, ReviewWriter writer,
                   ReviewPhotos photos, ReviewPublishing publishing, ReviewBonus bonus, ReviewMapper mapper,
                   SettingsService settings) {
        this.orders = orders;
        this.reviews = reviews;
        this.briefs = briefs;
        this.writer = writer;
        this.photos = photos;
        this.publishing = publishing;
        this.bonus = bonus;
        this.mapper = mapper;
        this.settings = settings;
    }

    /**
     * My delivered orders where something is left to do: a product without a review, or one whose photo would still
     * make the code bigger. Newest first. With {@code orderId} — that order alone, finished or not: the page checks by
     * it what was saved when an answer got lost.
     */
    @Transactional(readOnly = true)
    public List<OrderReviews> open(long userId, String orderId) {
        if (!enabled()) {
            return List.of();
        }
        byte[] only = orderId == null || orderId.isBlank() ? null : parseUuid(orderId);
        return describe(userId, orders.ofUser(userId).stream()
                .filter(o -> o.getStatus() == OrderStatus.DELIVERED)
                .filter(o -> only == null || Arrays.equals(o.getId(), only))
                .toList()).stream()
                .filter(o -> only != null || o.lines().stream().anyMatch(l -> l.review() == null || l.review().photoOffer() != null))
                .toList();
    }

    /**
     * Sends reviews of products of one order. An item without a rating only adds photos to the review the line has.
     * READ_COMMITTED for the reasons in {@link ReviewWriter}.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Sent submit(long userId, String orderId, List<SubmitRequest> items) {
        if (!enabled()) {
            throw new DomainException.BadRequest(ReviewError.REVIEWS_DISABLED);
        }
        Order order = orders.find(parseUuid(orderId))
                .filter(o -> o.getUserId() != null && o.getUserId() == userId)
                .orElseThrow(() -> new DomainException.BadRequest(ReviewError.NOT_YOUR_PRODUCT));
        bonus.lockOrder(order.getId());
        List<ProductReview> saved = new ArrayList<>();
        for (SubmitRequest item : inProductOrder(order, items)) {
            saved.add(item.rating() == null ? addPhotos(userId, item) : writer.save(userId, item));
        }
        Bonus earned = publishing.afterPublish(
                saved.stream().filter(r -> r.getStatus() == ReviewStatus.PUBLISHED).toList());
        return new Sent(mapper.toMine(saved), earned, describe(userId, List.of(order)).get(0));
    }

    /**
     * The items sorted by product: the rating of each is updated in this transaction, and two customers sending
     * reviews of the same products in a different order would deadlock on the product rows. Unsigned = the order of the
     * UUID strings, in which a checkout locks them.
     */
    private static List<SubmitRequest> inProductOrder(Order order, List<SubmitRequest> items) {
        if (items == null || items.isEmpty()) {
            throw new DomainException.BadRequest(ReviewError.NOT_REVIEWABLE);
        }
        Map<Long, OrderItem> lines = order.getItems().stream().collect(Collectors.toMap(OrderItem::getId, Function.identity()));
        Map<Long, SubmitRequest> byLine = new HashMap<>();
        for (SubmitRequest item : items) {
            if (item == null || !lines.containsKey(item.orderItemId())) {
                throw new DomainException.BadRequest(ReviewError.NOT_YOUR_PRODUCT);
            }
            byLine.put(item.orderItemId(), item);
        }
        return byLine.values().stream()
                .sorted(Comparator.comparing((SubmitRequest i) -> lines.get(i.orderItemId()).getProductId(), Arrays::compareUnsigned)
                        .thenComparing(SubmitRequest::orderItemId))
                .toList();
    }

    private ProductReview addPhotos(long userId, SubmitRequest item) {
        ProductReview own = reviews.findByOrderItemId(item.orderItemId())
                .filter(r -> r.getUserId() != null && r.getUserId() == userId)
                .orElseThrow(() -> new DomainException.BadRequest(ReviewError.RATING_OUT_OF_RANGE));
        reviews.findByIdForUpdate(own.getId()); // the photo limit is counted one request at a time
        if (!mapper.acceptsPhotos(own)) {
            throw new DomainException.BadRequest(ReviewError.PHOTOS_NOT_ACCEPTED);
        }
        photos.attach(own.getId(), userId, item.photoIds());
        return own;
    }

    private List<OrderReviews> describe(long userId, List<Order> delivered) {
        List<OrderItem> items = delivered.stream().flatMap(o -> o.getItems().stream())
                .filter(ReviewRules::isReviewableLine).toList();
        if (items.isEmpty()) {
            return List.of();
        }
        Map<Long, MyReview> written = mapper.toMine(reviews.findByOrderItemIdIn(items.stream().map(OrderItem::getId).toList()))
                .stream().collect(Collectors.toMap(MyReview::orderItemId, Function.identity()));
        Map<String, ProductBrief> infos = briefs.briefs(items.stream().map(OrderItem::getProductId).toList());
        Map<String, List<OrderReviewLine>> lines = new HashMap<>();
        for (OrderItem i : items) {
            lines.computeIfAbsent(UuidUtil.toString(i.getOrder().getId()), k -> new ArrayList<>())
                    .add(line(i, infos.get(UuidUtil.toString(i.getProductId())), written.get(i.getId())));
        }
        Map<String, Integer> photoReviews = new HashMap<>();
        lines.forEach((id, l) -> photoReviews.put(id, (int) l.stream().filter(OrderReviewing::mayHavePhoto).count()));
        Map<String, OrderBonus> bonuses = bonus.ofOrders(userId, photoReviews);
        return delivered.stream().filter(o -> lines.containsKey(UuidUtil.toString(o.getId()))).map(o -> {
            String id = UuidUtil.toString(o.getId());
            return new OrderReviews(id, o.getDeliveredAt(), lines.get(id), bonuses.get(id));
        }).toList();
    }

    private static OrderReviewLine line(OrderItem i, ProductBrief info, MyReview review) {
        return new OrderReviewLine(i.getId(), UuidUtil.toString(i.getProductId()), info == null ? null : info.slug(),
                ReviewMapper.titleOf(i, info), i.getVariantNameSnapshot(), info == null ? null : info.imageUrl(), review);
    }

    /** Has a photo, or can still get one: together these lines are how far the code can grow. */
    private static boolean mayHavePhoto(OrderReviewLine line) {
        MyReview r = line.review();
        return r == null || r.canAddPhotos() || (!r.photos().isEmpty() && !"HIDDEN".equals(r.status()));
    }

    private boolean enabled() {
        return settings.get(ReviewSettings.REVIEWS_ENABLED, true);
    }

    private static byte[] parseUuid(String id) {
        try {
            return UuidUtil.toBytes(id.trim());
        } catch (IllegalArgumentException e) {
            throw new DomainException.NotFound(ReviewError.REVIEW_NOT_FOUND);
        }
    }
}
