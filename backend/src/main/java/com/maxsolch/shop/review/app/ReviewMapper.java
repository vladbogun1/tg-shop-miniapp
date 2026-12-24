package com.maxsolch.shop.review.app;

import com.maxsolch.shop.customer.domain.User;
import com.maxsolch.shop.order.app.OrderLines;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.customer.app.Customers;
import com.maxsolch.shop.review.app.ReviewDtos.AdminReview;
import com.maxsolch.shop.review.app.ReviewDtos.BonusOffer;
import com.maxsolch.shop.review.app.ReviewDtos.BonusOffers;
import com.maxsolch.shop.review.app.ReviewDtos.MyReview;
import com.maxsolch.shop.review.app.ReviewDtos.Photo;
import com.maxsolch.shop.review.domain.ProductReview;
import com.maxsolch.shop.review.domain.ReviewPhoto;
import com.maxsolch.shop.review.domain.ReviewRules;
import com.maxsolch.shop.review.domain.ReviewStatus;
import com.maxsolch.shop.settings.app.SettingsService;
import com.maxsolch.shop.catalog.app.ProductBriefs;
import com.maxsolch.shop.review.infra.ReviewStore;
import com.maxsolch.shop.catalog.domain.ProductBrief;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Review rows to what the apps get (customer's own reviews, admin list), with the product and order line they are about. */
@Component
public class ReviewMapper {

    private final ProductBriefs briefs;
    private final OrderLines orderLines;
    private final Customers users;
    private final ReviewPhotos photos;
    private final ReviewBonus bonus;
    private final SettingsService settings;

    public ReviewMapper(ProductBriefs briefs, OrderLines orderLines, Customers users,
                        ReviewPhotos photos, ReviewBonus bonus, SettingsService settings) {
        this.briefs = briefs;
        this.orderLines = orderLines;
        this.users = users;
        this.photos = photos;
        this.bonus = bonus;
        this.settings = settings;
    }

    ProductBrief infoOf(byte[] productId) {
        return briefs.briefs(List.of(productId)).get(UuidUtil.toString(productId));
    }

    Map<Long, OrderItem> linesOf(List<ProductReview> list) {
        Set<Long> ids = list.stream().map(ProductReview::getOrderItemId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        if (ids.isEmpty()) {
            return new HashMap<>(); // a null orderItemId (order deleted) is looked up too — no Map.of()
        }
        return orderLines.findAll(ids).stream().collect(Collectors.toMap(OrderItem::getId, Function.identity()));
    }

    Map<Long, List<Photo>> photosOf(List<ProductReview> list) {
        return photos.of(list.stream().map(ProductReview::getId).toList());
    }

    static String variantOf(OrderItem line) {
        return line == null ? null : line.getVariantNameSnapshot();
    }

    static String titleOf(OrderItem line, ProductBrief info) {
        if (info != null && info.title() != null) {
            return info.title();
        }
        return line == null ? null : line.getTitleSnapshot();
    }

    /**
     * May photos be added to this review? With premoderation on, a review that was checked takes no more: they would
     * be seen by everybody unchecked.
     */
    boolean acceptsPhotos(ProductReview r) {
        return r.getStatus() == ReviewStatus.PENDING || (r.getStatus() == ReviewStatus.PUBLISHED
                && !settings.get(ReviewSettings.REVIEWS_PREMODERATION, true));
    }

    MyReview toMine(ProductReview r) {
        return toMine(List.of(r)).get(0);
    }

    private MyReview toMine(ProductReview r, OrderItem line, ProductBrief info, List<Photo> pictures,
                            BonusOffers offers) {
        boolean canAdd = acceptsPhotos(r) && pictures.size() < ReviewPhoto.MAX_PER_REVIEW;
        BonusOffer photoOffer = canAdd && pictures.isEmpty() && offers != null && ReviewRules.earnsBonus(line)
                ? offers.withPhoto() : null;
        return new MyReview(r.getId(), r.getOrderItemId() == null ? 0 : r.getOrderItemId(),
                r.getOrderId() == null ? null : UuidUtil.toString(r.getOrderId()),
                UuidUtil.toString(r.getProductId()), info == null ? null : info.slug(), titleOf(line, info),
                variantOf(line), info == null ? null : info.imageUrl(), r.getRating(), r.getText(),
                r.getStatus().name(), r.getStatus() == ReviewStatus.PENDING, r.getAdminReply(),
                r.getCreatedAt(), r.getPublishedAt(), pictures, canAdd, photoOffer);
    }

    /** Reviews of one customer. */
    List<MyReview> toMine(List<ProductReview> mine) {
        if (mine.isEmpty()) {
            return List.of();
        }
        Map<Long, List<Photo>> pictures = photosOf(mine);
        Map<String, BonusOffers> offers = bonus.offersFor(mine.get(0).getUserId(),
                mine.stream().map(ProductReview::getOrderId).filter(Objects::nonNull).toList());
        Map<Long, OrderItem> lines = linesOf(mine);
        Map<String, ProductBrief> infos = briefs.briefs(mine.stream().map(ProductReview::getProductId).toList());
        return mine.stream()
                .map(r -> toMine(r, lines.get(r.getOrderItemId()), infos.get(UuidUtil.toString(r.getProductId())),
                        pictures.getOrDefault(r.getId(), List.of()),
                        r.getOrderId() == null ? null : offers.get(UuidUtil.toString(r.getOrderId()))))
                .toList();
    }

    List<AdminReview> toAdmin(List<ProductReview> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, OrderItem> lines = linesOf(list);
        Map<String, ProductBrief> infos = briefs.briefs(list.stream().map(ProductReview::getProductId).toList());
        Map<Long, List<Photo>> pictures = photosOf(list);
        Map<Long, User> people = new HashMap<>();
        users.findAllById(list.stream().map(ProductReview::getUserId).collect(Collectors.toSet()))
                .forEach(u -> people.put(u.getTelegramUserId(), u));
        return list.stream().map(r -> {
            OrderItem line = lines.get(r.getOrderItemId());
            ProductBrief info = infos.get(UuidUtil.toString(r.getProductId()));
            User u = people.get(r.getUserId());
            return new AdminReview(r.getId(), r.getStatus().name(), r.getRating(), r.getText(), r.getAuthorName(),
                    UuidUtil.toString(r.getProductId()), titleOf(line, info), info == null ? null : info.slug(),
                    variantOf(line), r.getOrderId() == null ? null : UuidUtil.toString(r.getOrderId()),
                    ReviewStore.shortId(r.getOrderId()), r.getUserId(), customerName(u), r.getAdminReply(),
                    r.getAdminReplyAt(), r.getCreatedAt(), r.getUpdatedAt(), r.getPublishedAt(),
                    pictures.getOrDefault(r.getId(), List.of()));
        }).toList();
    }

    private static String customerName(User u) {
        if (u == null) {
            return null;
        }
        String name = ((u.getFirstName() == null ? "" : u.getFirstName()) + " "
                + (u.getLastName() == null ? "" : u.getLastName())).trim();
        if (u.getUsername() != null && !u.getUsername().isBlank()) {
            name = name.isEmpty() ? "@" + u.getUsername() : name + " (@" + u.getUsername() + ")";
        }
        return name.isEmpty() ? null : name;
    }
}
