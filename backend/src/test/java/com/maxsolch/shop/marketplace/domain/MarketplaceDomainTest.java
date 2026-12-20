package com.maxsolch.shop.marketplace.domain;

import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Password cipher, markup, the shadow review of an order, and the account's rules. */
class MarketplaceDomainTest {

    private static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");
    private static final byte[] KEY = new byte[32];

    static {
        for (int i = 0; i < KEY.length; i++) {
            KEY[i] = (byte) (i * 7 + 1);
        }
    }

    @Test
    void passwordRoundTripsOnlyForItsOwnAccount() {
        CredentialCipher cipher = new CredentialCipher(KEY);
        String enc = cipher.encrypt("секрет-1", "ROZETKA", 5);

        assertThat(enc).startsWith("v1:").doesNotContain("секрет");
        assertThat(cipher.decrypt(enc, "ROZETKA", 5)).isEqualTo("секрет-1");
        assertThat(cipher.encrypt("секрет-1", "ROZETKA", 5)).isNotEqualTo(enc); // random IV
        assertThatThrownBy(() -> cipher.decrypt(enc, "ROZETKA", 6)).isInstanceOf(IllegalStateException.class);
        byte[] other = KEY.clone();
        other[0] ^= 1;
        assertThatThrownBy(() -> new CredentialCipher(other).decrypt(enc, "ROZETKA", 5))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void priceCoversTheCommissionAndAddsTheExtra() {
        // 1000 ₴ on the site, 10.8 % cut: 1000 / 0.892 = 1121.08 → 1122; Rozetka keeps 121.18, 1000.82 is left
        assertThat(Markup.price(100_000, 1080, 0)).isEqualTo(112_200);
        assertThat(112_200 - Math.round(112_200 * 0.108)).isGreaterThanOrEqualTo(100_000);
        // +5 % of our own on top: 1050 / 0.892 = 1177.13 → 1178
        assertThat(Markup.price(100_000, 1080, 500)).isEqualTo(117_800);
        assertThat(Markup.price(100_000, 0, 0)).isEqualTo(100_000);
        assertThat(Markup.price(99_950, 0, 1000)).isEqualTo(110_000); // 1099.45 → 1100
        assertThat(Markup.price(0, 1080, 0)).isZero();
    }

    @Test
    void orderWithAnUnlinkedLineIsAConflictAsAWhole() {
        RozetkaGateway.Order order = order(26, purchase(2, 111, 1), purchase(1, 222, 2));
        ShadowReview linked = ShadowReview.of(order, Map.of(111L, new ShadowReview.ListingRef(7, true),
                222L, new ShadowReview.ListingRef(8, true)));
        ShadowReview missing = ShadowReview.of(order, Map.of(111L, new ShadowReview.ListingRef(7, true)));
        ShadowReview paused = ShadowReview.of(order, Map.of(111L, new ShadowReview.ListingRef(7, true),
                222L, new ShadowReview.ListingRef(8, false)));

        assertThat(ShadowReview.ours(order, Map.of(111L, new ShadowReview.ListingRef(7, false)))).isTrue();
        assertThat(ShadowReview.ours(order, Map.of(999L, new ShadowReview.ListingRef(7, true)))).isFalse();
        assertThat(linked.state()).isEqualTo(ShadowReview.SHADOW);
        assertThat(linked.reason()).isNull();
        assertThat(linked.lines()).extracting(l -> l.purchase().id()).containsExactly(1L, 2L);
        assertThat(missing.state()).isEqualTo(ShadowReview.CONFLICT);
        assertThat(missing.reason()).contains("#222").doesNotContain("#111");
        assertThat(paused.state()).isEqualTo(ShadowReview.CONFLICT);
        assertThat(paused.reason()).contains("паузе");
    }

    @Test
    void sameSnapshotIsNotTakenTwiceAndAStatusChangeIs() {
        Map<Long, ShadowReview.ListingRef> refs = Map.of(111L, new ShadowReview.ListingRef(7, true));
        RozetkaGateway.Order first = order(1, purchase(1, 111, 1));
        MarketplaceOrder row = MarketplaceOrder.seen(3, first.id(), NOW);

        assertThat(row.take(first, ShadowReview.of(first, refs), NOW)).isTrue();
        assertThat(row.take(first, ShadowReview.of(first, refs), NOW.plusSeconds(60))).isFalse();
        assertThat(row.getLastSeenAt()).isEqualTo(NOW.plusSeconds(60));
        RozetkaGateway.Order shipped = order(3, purchase(1, 111, 1));
        assertThat(row.take(shipped, ShadowReview.of(shipped, refs), NOW)).isTrue();
        assertThat(row.getExternalStatus()).isEqualTo(3);
        assertThat(row.getItems()).hasSize(1);
        assertThat(row.getItems().get(0).getListingId()).isEqualTo(7L);
    }

    @Test
    void anotherStoreIsRefusedWhileItemsAreLinkedToTheOldOne() {
        MarketplaceAccount a = MarketplaceAccount.open(MarketplaceAccount.ROZETKA);
        a.connect("u", "v1:x", 100, "Старий", false, NOW);

        assertThatThrownBy(() -> a.connect("u2", "v1:y", 200, "Новий", true, NOW))
                .isInstanceOf(DomainException.Conflict.class);
        a.connect("u2", "v1:y", 200, "Новий", false, NOW);
        assertThat(a.getMarketId()).isEqualTo(200L);
    }

    @Test
    void switchingOnStartsTheCursorNowAndNeedsALogin() {
        MarketplaceAccount a = MarketplaceAccount.open(MarketplaceAccount.ROZETKA);
        assertThatThrownBy(() -> a.switchTo(MarketplaceMode.SHADOW, NOW)).isInstanceOf(DomainException.Conflict.class);

        a.connect("u", "v1:x", 100, "Магазин", false, NOW.minusSeconds(3600));
        a.switchTo(MarketplaceMode.SHADOW, NOW);
        assertThat(a.getOrdersCursor()).isEqualTo(NOW); // older orders are history, not work
        a.polled(NOW.minusSeconds(10), NOW);
        assertThat(a.getOrdersCursor()).isEqualTo(NOW); // never moves back

        a.disconnect();
        assertThat(a.connected()).isFalse();
        assertThat(a.getMode()).isEqualTo(MarketplaceMode.OFF);
        assertThatThrownBy(() -> a.changeCommission(-1)).isInstanceOf(DomainException.BadRequest.class);
    }

    private static RozetkaGateway.Order order(int status, RozetkaGateway.Purchase... purchases) {
        return new RozetkaGateway.Order(900, status, 1, 50_000, LocalDateTime.of(2026, 12, 20, 16, 23),
                LocalDateTime.of(2026, 12, 20, 16, 24), List.of(purchases));
    }

    private static RozetkaGateway.Purchase purchase(long id, long itemId, int qty) {
        return new RozetkaGateway.Purchase(id, itemId, "Миша " + itemId, qty, 25_000);
    }
}
