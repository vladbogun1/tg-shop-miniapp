package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.catalog.app.CatalogDirectory;
import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.CatalogSnapshot;
import com.maxsolch.shop.marketing.app.AdDtos.AdLinkDto;
import com.maxsolch.shop.marketing.domain.AdLink;
import com.maxsolch.shop.marketing.domain.AdTarget;
import com.maxsolch.shop.marketing.infra.MarketingProperties;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns stored links into addresses to paste into an ad. The address is built from today's slug, so a link copied again
 * after a rename is right. The full address is used on purpose instead of a short redirect: one thing less that can be
 * down while the ad is being paid for.
 */
@Component
class AdLinkUrls {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private record Place(String title, String slug) {
    }

    private final Products products;
    private final CatalogDirectory catalog;
    private final MarketingProperties props;
    private final ShopZone zone;

    AdLinkUrls(Products products, CatalogDirectory catalog, MarketingProperties props, ShopZone zone) {
        this.products = products;
        this.catalog = catalog;
        this.props = props;
        this.zone = zone;
    }

    List<AdLinkDto> describe(List<AdLink> links) {
        Map<String, Place> places = places(links);
        return links.stream().map(l -> dto(l, places)).toList();
    }

    boolean exists(AdTarget target, byte[] id) {
        return switch (target) {
            case PRODUCT -> products.findById(id).isPresent();
            case CATEGORY -> category(UuidUtil.toString(id)) != null;
            case HOME, SEARCH -> true;
        };
    }

    private AdLinkDto dto(AdLink l, Map<String, Place> places) {
        String targetId = UuidUtil.toString(l.targetId());
        Place place = targetId == null ? null : places.get(targetId);
        return new AdLinkDto(l.code(), l.name(), l.placement(), l.target(), targetId,
                place == null ? null : place.title(), l.targetQuery(), l.locale(), url(l, place), l.system(),
                l.archivedAt() != null, l.createdAt());
    }

    private Map<String, Place> places(List<AdLink> links) {
        Map<String, Place> out = new HashMap<>();
        List<byte[]> ids = links.stream().filter(l -> l.target() == AdTarget.PRODUCT).map(AdLink::targetId).toList();
        products.findAllById(ids).forEach(p -> out.put(UuidUtil.toString(p.getId()), new Place(p.getTitle(), p.getSlug())));
        links.stream().filter(l -> l.target() == AdTarget.CATEGORY).map(l -> UuidUtil.toString(l.targetId())).distinct()
                .forEach(id -> {
                    CatalogSnapshot.Cat c = category(id);
                    if (c != null) {
                        out.put(id, new Place(c.name(), c.slug()));
                    }
                });
        return out;
    }

    private CatalogSnapshot.Cat category(String id) {
        return catalog.snapshot().categories().stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
    }

    private String url(AdLink l, Place place) {
        if (l.system()) {
            return null;
        }
        if (l.placement().opensMiniApp()) {
            String bot = props.getTelegram().getBotUsername();
            return blank(bot) ? null : "https://t.me/" + bot.replace("@", "") + "?startapp=ad_" + l.code();
        }
        String base = props.getSite().getBaseUrl();
        if (blank(base) || (l.targetId() != null && place == null)) {
            return null;
        }
        String lang = "uk".equals(l.locale()) ? "" : "/" + l.locale();
        String path = switch (l.target()) {
            case HOME -> lang.isEmpty() ? "/" : lang;
            case PRODUCT -> lang + "/product/" + place.slug();
            case CATEGORY -> lang + "/catalog/" + place.slug();
            case SEARCH -> lang + "/search?q=" + URLEncoder.encode(l.targetQuery(), StandardCharsets.UTF_8);
        };
        String campaign = DAY.format(l.createdAt().atZone(zone.zone()).toLocalDate()) + "_" + l.code();
        return base.replaceAll("/+$", "") + path + (path.contains("?") ? "&" : "?")
                + "utm_source=" + l.placement().source() + "&utm_medium=" + l.placement().medium()
                + "&utm_campaign=" + campaign + "&utm_content=" + l.code();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
