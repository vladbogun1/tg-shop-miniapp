package com.maxsolch.shop.marketing.app;

import com.maxsolch.shop.analytics.app.StaffVisitors;
import com.maxsolch.shop.marketing.app.AdDtos.AdChoiceDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdChoiceInput;
import com.maxsolch.shop.marketing.app.AdDtos.AdTouchDto;
import com.maxsolch.shop.marketing.app.AdDtos.AdTouchOpen;
import com.maxsolch.shop.marketing.app.AdDtos.AdTouchUpdate;
import com.maxsolch.shop.marketing.domain.AdCode;
import com.maxsolch.shop.marketing.domain.AdLink;
import com.maxsolch.shop.marketing.domain.AdTouch;
import com.maxsolch.shop.marketing.infra.AdLinkStore;
import com.maxsolch.shop.marketing.infra.AdTouchStore;
import com.maxsolch.shop.marketing.infra.MarketingProperties;
import com.maxsolch.shop.platform.security.AuthPrincipal;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.platform.web.CurrentActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Visits from ads. The browser gets a random key of its visit and reports with it what happened next; a visit becomes a
 * customer's when they are signed in, or when they confirm the sign-in in the bot.
 */
@Service
public class AdTouches {

    private static final AdTouchDto NOT_AN_AD = new AdTouchDto(null, false, null, null);
    private static final int MAX_CLICK_ID = 512;
    private static final int MAX_PATH = 255;
    /** As many visits as a browser remembers. */
    private static final int MAX_CHOICE = 30;

    private final AdTouchStore touches;
    private final AdLinkStore links;
    private final AdEventQueue events;
    private final AdOrders orders;
    private final StaffVisitors staff;
    private final CurrentActor actor;
    private final MarketingProperties props;
    private final Clock clock;

    AdTouches(AdTouchStore touches, AdLinkStore links, AdEventQueue events, AdOrders orders, StaffVisitors staff,
              CurrentActor actor, MarketingProperties props, Clock clock) {
        this.touches = touches;
        this.links = links;
        this.events = events;
        this.orders = orders;
        this.staff = staff;
        this.actor = actor;
        this.props = props;
        this.clock = clock;
    }

    /** {@code count} is false for the shop's own browsers and for bots: they get the target, but no visit. */
    @Transactional
    public AdTouchDto open(AdTouchOpen in, boolean miniApp, boolean count) {
        String clickId = clickId(in.ttclid());
        AdLink link = linkOf(in, clickId);
        if (link == null) {
            return NOT_AN_AD;
        }
        Long user = user();
        AdTouch touch = null;
        if (count && (user == null || !staff.get().telegramIds().contains(user))) {
            touch = visit(in, link, clickId, miniApp);
            if (user != null) {
                touches.bind(touch.id(), user, now());
            }
            if (Boolean.TRUE.equals(in.refused())) {
                touches.refuse(List.of(touch.id()), user, now());
            }
        }
        return new AdTouchDto(touch == null ? null : UuidUtil.toString(touch.id()),
                touch != null && touch.ttclid() != null && events.active(),
                link.target(), UuidUtil.toString(link.targetId()));
    }

    /** An unknown key is ignored: the browser may keep one from a database that was replaced. */
    @Transactional
    public void update(String touchId, AdTouchUpdate in) {
        byte[] id = uuid(touchId);
        if (id == null || touches.byId(id).isEmpty()) {
            return;
        }
        Long user = user();
        if (user != null) {
            touches.bind(id, user, now());
        } else if (in.loginId() != null && uuid(in.loginId()) != null) {
            touches.startLogin(id, uuid(in.loginId()));
        }
        if (in.consent() != null) {
            answer(!in.consent(), List.of(id), user);
        }
        // Read after the binding and the answer: both can carry a refusal.
        AdTouch touch = touches.byId(id).orElseThrow();
        if (Boolean.TRUE.equals(in.checkout()) && touches.checkout(id, now())) {
            events.checkout(touch);
        }
        if (in.event() != null && uuid(in.productId()) != null) {
            events.product(touch, in.event(), uuid(in.productId()));
        }
        if (uuid(in.orderId()) != null) {
            orders.guestOrdered(touch, uuid(in.orderId()));
        }
    }

    /** The visitor's answer about TikTok. Counts even while the sending is off. */
    @Transactional
    public AdChoiceDto choose(AdChoiceInput in) {
        Long user = user();
        if (in.refused() != null) {
            List<byte[]> ids = in.touchIds() == null ? List.of()
                    : in.touchIds().stream().limit(MAX_CHOICE).map(AdTouches::uuid).filter(Objects::nonNull).toList();
            if (user != null && in.refused()) {
                // A visit left unbound would keep this refusal past a later "allow" and bring it back when bound.
                ids.forEach(id -> touches.bind(id, user, now()));
            }
            answer(in.refused(), ids, user);
        }
        return new AdChoiceDto(user == null ? Boolean.TRUE.equals(in.refused()) : touches.optedOut(user), user != null);
    }

    private void answer(boolean refused, List<byte[]> ids, Long user) {
        if (refused) {
            touches.refuse(ids, user, now());
        } else {
            touches.allow(ids, user, now());
        }
    }

    private AdLink linkOf(AdTouchOpen in, String clickId) {
        AdLink own = Optional.ofNullable(AdCode.clean(in.code())).flatMap(links::byCode).orElse(null);
        if (own != null) {
            return own;
        }
        boolean fromTikTok = clickId != null || "tiktok".equalsIgnoreCase(in.source());
        return fromTikTok ? links.byCode(AdLink.UNMARKED_TIKTOK).orElse(null) : null;
    }

    private AdTouch visit(AdTouchOpen in, AdLink link, String clickId, boolean miniApp) {
        Instant now = now();
        String hash = clickId == null ? null : sha256(clickId);
        Optional<AdTouch> known = hash != null ? touches.byClick(hash) : sameVisit(in, link, now);
        if (known.isPresent()) {
            return known.get();
        }
        AdTouch fresh = new AdTouch(UuidUtil.randomBytes(), link.id(), miniApp ? "MINIAPP" : "WEB",
                props.getMarketing().getTiktok().active() ? clickId : null, path(in.path()), null, now, null);
        return touches.insert(fresh, hash) ? fresh : touches.byClickJustStored(hash).orElse(fresh);
    }

    private Optional<AdTouch> sameVisit(AdTouchOpen in, AdLink link, Instant now) {
        return Optional.ofNullable(uuid(in.previous())).flatMap(touches::byId)
                .filter(t -> t.linkId() == link.id() && t.clickedAt().plus(AdTouch.SAME_VISIT).isAfter(now));
    }

    private Long user() {
        return actor.principalIfPresent().map(AuthPrincipal::telegramUserId).orElse(null);
    }

    /** Whole seconds, as the TIMESTAMP columns store them: rounding up would put the click after the order. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.SECONDS);
    }

    private static String clickId(String raw) {
        return raw == null || raw.isBlank() || raw.length() > MAX_CLICK_ID ? null : raw.trim();
    }

    /** The page only: whatever stands in the query may be personal. */
    private static String path(String raw) {
        if (raw == null || !raw.startsWith("/")) {
            return null;
        }
        String p = raw.split("[?#]", 2)[0];
        return p.length() > MAX_PATH ? p.substring(0, MAX_PATH) : p;
    }

    private static byte[] uuid(String raw) {
        try {
            return raw == null || raw.isBlank() ? null : UuidUtil.toBytes(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
