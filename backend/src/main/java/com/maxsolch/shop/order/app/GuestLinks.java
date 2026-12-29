package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderGuest;
import com.maxsolch.shop.platform.config.AppProperties;
import com.maxsolch.shop.platform.i18n.AppLocale;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/**
 * The keys of a guest order. The link of the letters carries a token after {@code #}, so it never reaches a server
 * log or a Referer; the site exchanges it for a session (a cookie of this one order). Both are signatures over the
 * order and {@link OrderGuest#getLinkVersion()}: nothing is stored, and a new version closes them all.
 */
@Component
public class GuestLinks {

    public static final Duration SESSION = Duration.ofDays(30);

    /** @param origin the browser the order was placed in: it may correct the address of the letters */
    public record Session(boolean origin) {
    }

    private final SecretKeySpec key;
    private final String site;
    private final Clock clock;

    public GuestLinks(AppProperties props, Clock clock) {
        String secret = props.getSecurity().getJwtSecret();
        this.key = new SecretKeySpec(("guest-order:" + (secret == null ? "" : secret)).getBytes(StandardCharsets.UTF_8),
                "HmacSHA256");
        String base = props.getSite().getBaseUrl();
        this.site = base == null ? "" : base.replaceAll("/+$", "");
        this.clock = clock;
    }

    public String site() {
        return site;
    }

    /** The order's page for the letters. */
    public String url(Order order, OrderGuest guest) {
        return page(order) + "#" + token(guest);
    }

    /** The same page opened at the chat. */
    public String chatUrl(Order order, OrderGuest guest) {
        return page(order) + "?chat=1#" + token(guest);
    }

    private String page(Order order) {
        return site + AppLocale.parseOrDefault(order.getGuestLocale()).sitePrefix() + "/o/" + UuidUtil.toString(order.getId());
    }

    private String token(OrderGuest guest) {
        return text(sign("link|" + id(guest) + "|" + guest.getLinkVersion()));
    }

    public boolean opens(OrderGuest guest, String token) {
        return token != null && same(token(guest), token);
    }

    public String session(OrderGuest guest, boolean origin) {
        String head = guest.getLinkVersion() + "." + (origin ? 1 : 0) + "."
                + clock.instant().plus(SESSION).getEpochSecond();
        return head + "." + text(sign("session|" + id(guest) + "|" + head));
    }

    /** The session of this order, or null when the value is not one, has expired or was closed by a new version. */
    public Session read(OrderGuest guest, String value) {
        int cut = value == null ? -1 : value.lastIndexOf('.');
        if (cut < 0) {
            return null;
        }
        String head = value.substring(0, cut);
        if (!same(text(sign("session|" + id(guest) + "|" + head)), value.substring(cut + 1))) {
            return null;
        }
        // Signed by us, so it has our shape.
        String[] parts = head.split("\\.");
        boolean alive = Integer.parseInt(parts[0]) == guest.getLinkVersion()
                && Instant.ofEpochSecond(Long.parseLong(parts[2])).isAfter(clock.instant());
        return alive ? new Session("1".equals(parts[1])) : null;
    }

    /** Keyed, so the stored value does not give the address away. */
    byte[] hashIp(String ip) {
        return sign("ip|" + ip);
    }

    byte[] hashKey(String idempotencyKey) {
        return sign("key|" + idempotencyKey);
    }

    /** Bound to who asked and for which mailbox: a code is of no use to anybody else. */
    byte[] hashClaimCode(long userId, String email, String code) {
        return sign("claim|" + userId + "|" + email + "|" + code);
    }

    private static String id(OrderGuest guest) {
        return UuidUtil.toString(guest.getOrderId());
    }

    private byte[] sign(String what) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac.doFinal(what.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }

    private static String text(byte[] signature) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
    }

    private static boolean same(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
