package com.maxsolch.shop.it;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.marketplace.app.MarketplaceAccounts;
import com.maxsolch.shop.marketplace.app.MarketplaceListingWrites;
import com.maxsolch.shop.marketplace.app.MarketplaceListings;
import com.maxsolch.shop.marketplace.app.ShadowOrderPoll;
import com.maxsolch.shop.marketplace.app.ShadowOrders;
import com.maxsolch.shop.marketplace.domain.MarketplaceMode;
import com.maxsolch.shop.marketplace.domain.RozetkaGateway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * The Rozetka store end to end on MySQL, Rozetka itself faked: sign in (the password is stored encrypted), link an
 * item, switch to SHADOW, poll — the order with an unlinked line is a conflict, the linked one is shadow, a second
 * poll of the same orders changes nothing, and no shop order or stock is touched.
 */
@TestPropertySource(properties = {
        "app.marketplace.master-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
        "app.marketplace.rozetka.http-enabled=true",
        "app.marketplace.rozetka.poll-cron=-"
})
class MarketplaceShadowIT extends AbstractMysqlIT {

    private static final long MARKET = 4242;

    @MockitoBean
    RozetkaGateway rozetka;

    @Autowired
    MarketplaceAccounts accounts;
    @Autowired
    MarketplaceListingWrites listingWrites;
    @Autowired
    MarketplaceListings listings;
    @Autowired
    ShadowOrderPoll poll;
    @Autowired
    ShadowOrders shadow;

    @Test
    void shadowPollJournalsOrdersWithoutTouchingTheShop() {
        when(rozetka.login(anyString(), anyString())).thenReturn(new RozetkaGateway.Session("tok", MARKET, "Тест"));
        MarketplaceAccounts.AccountView view = accounts.connect("seller@test", "pa55-word");
        assertThat(view.connected()).isTrue();
        String stored = jdbc.queryForObject("SELECT password_enc FROM marketplace_accounts WHERE channel='ROZETKA'",
                String.class);
        assertThat(stored).startsWith("v1:").doesNotContain("pa55");

        Product product = product(100_000, 3);
        long linkedItem = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        long strangerItem = linkedItem + 1;
        long listingId = listingWrites.link(linkedItem, "Миша на Розетці", id(product), null).getId();
        assertThat(listings.linked()).anySatisfy(l -> {
            assertThat(l.externalItemId()).isEqualTo(linkedItem);
            assertThat(l.ourStock()).isEqualTo(3);
            assertThat(l.suggestedPriceMinor()).isEqualTo(112_200); // 1000 ₴ / (1 − 10.8 %)
        });
        listingWrites.extraMarkup(listingId, 500);
        assertThat(listings.linked()).filteredOn(l -> l.id() == listingId).singleElement().satisfies(l -> {
            assertThat(l.extraMarkupBp()).isEqualTo(500);
            assertThat(l.suggestedPriceMinor()).isEqualTo(117_800); // 1050 ₴ / (1 − 10.8 %)
        });

        accounts.settings(MarketplaceMode.SHADOW, null);
        long okId = linkedItem;
        long conflictId = linkedItem + 7;
        RozetkaGateway.Order ok = order(okId, new RozetkaGateway.Purchase(1, linkedItem, "Миша", 1, 110_000));
        RozetkaGateway.Order conflict = order(conflictId,
                new RozetkaGateway.Purchase(2, linkedItem, "Миша", 1, 110_000),
                new RozetkaGateway.Purchase(3, strangerItem, "Чужий", 1, 5_000));
        // another seller's order in the shared cabinet (only their item): not stored at all
        long foreignId = linkedItem + 9;
        RozetkaGateway.Order foreign = order(foreignId, new RozetkaGateway.Purchase(4, strangerItem, "Ноутбук", 1, 3_000_000));
        when(rozetka.orders(eq("tok"), any(LocalDateTime.class), anyInt()))
                .thenReturn(new RozetkaGateway.Chunk<>(List.of(ok, conflict, foreign), 1));
        int ordersBefore = jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class);

        poll.pollAll();
        poll.pollAll();

        List<ShadowOrders.ShadowOrderRow> rows = shadow.list(null, 200);
        assertThat(rows).filteredOn(r -> r.externalOrderId() == okId).singleElement().satisfies(r -> {
            assertThat(r.state()).isEqualTo("SHADOW");
            assertThat(r.lines()).singleElement().satisfies(l -> assertThat(l.listingId()).isNotNull());
        });
        assertThat(rows).filteredOn(r -> r.externalOrderId() == conflictId).singleElement().satisfies(r -> {
            assertThat(r.state()).isEqualTo("CONFLICT");
            assertThat(r.conflictReason()).contains("#" + strangerItem);
            assertThat(r.lines()).hasSize(2);
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM marketplace_orders WHERE external_order_id IN (?, ?)",
                Integer.class, okId, conflictId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM marketplace_orders WHERE external_order_id = ?",
                Integer.class, foreignId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class)).isEqualTo(ordersBefore);
        assertThat(stockOf(product)).isEqualTo(3);
        assertThat(accounts.view().lastPollAt()).isNotNull();
        assertThat(accounts.view().lastError()).isNull();

        // the same order comes back with a new status and the same purchase ids: lines are replaced, not doubled
        RozetkaGateway.Order okShipped = new RozetkaGateway.Order(okId, 3, 2, ok.totalMinor(), ok.created(),
                ok.changed().plusHours(1), ok.purchases());
        when(rozetka.orders(eq("tok"), any(LocalDateTime.class), anyInt()))
                .thenReturn(new RozetkaGateway.Chunk<>(List.of(okShipped), 1));
        poll.pollAll();
        assertThat(shadow.list(null, 200)).filteredOn(r -> r.externalOrderId() == okId).singleElement()
                .satisfies(r -> {
                    assertThat(r.status()).isEqualTo(3);
                    assertThat(r.lines()).hasSize(1);
                });
        assertThat(accounts.view().lastError()).isNull();

        accounts.settings(MarketplaceMode.OFF, null);
    }

    private static RozetkaGateway.Order order(long id, RozetkaGateway.Purchase... purchases) {
        LocalDateTime at = LocalDateTime.of(2026, 12, 21, 12, 0);
        long total = 0;
        for (RozetkaGateway.Purchase p : purchases) {
            total += p.priceMinor() * p.quantity();
        }
        return new RozetkaGateway.Order(id, 1, 1, total, at, at, List.of(purchases));
    }
}
