package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.OrderPayments;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.procurement.app.SupplyOldStock.SupplyOldGoods;
import com.maxsolch.shop.procurement.app.SupplyOldStock.SupplyOldPrice;
import com.maxsolch.shop.procurement.app.SupplyOldStock.SupplyOldPricesDone;
import com.maxsolch.shop.procurement.app.SupplyOldStock.SupplyOldPricesPreview;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The purchase price of goods that came by no supply. */
class SupplyOldStockIT extends AbstractSupplyReceivingIT {

    @Autowired
    private SupplyOldStock stock;
    @Autowired
    private Checkout checkout;
    @Autowired
    private OrderPayments payments;
    @Autowired
    private CacheManager caches;

    private void sell(Product p, int qty, long user, String phone) {
        Order o = checkout.createOrder(checkout(user, phone, p, qty));
        payments.markPaid(o.getId(), o.getTotalMinor());
        caches.getCache("metricsFacts").clear();
    }

    private List<SupplyOldGoods> of(Product p) {
        return stock.all().stream().filter(r -> r.productId().equals(id(p))).toList();
    }

    private static SupplyOldPrice price(SupplyOldGoods r, Long unit) {
        return new SupplyOldPrice(r.lots(), UUID.fromString(r.productId()), null, r.unitMinor(), unit);
    }

    private void write(String reason, SupplyOldPrice... prices) {
        stock.apply(key(), List.of(prices), reason, stock.preview(List.of(prices)).token());
    }

    private void cost(Product p, String which, Long unit) {
        jdbc.update("UPDATE stock_lots SET unit_cost_minor = ? WHERE id = (SELECT x.id FROM (SELECT " + which + "(id) id FROM stock_lots WHERE product_id = ?) x)", unit, p.getId());
    }

    @Test
    void thePriceReachesWhatIsLeftAndWhatIsSoldAndIsSeenFirst() {
        Product mouse = shown(100_000, 2, 3);
        sell(mouse, 3, 9_841_011L, "+380674481011");
        SupplyOldGoods row = of(mouse).getFirst();
        assertThat(List.of(row.units(), row.gone(), row.lots().size())).containsExactly(2, 3, 2);
        assertThat(row.unitMinor()).isNull();

        SupplyOldPricesPreview p = stock.preview(List.of(price(row, 40_000L)));
        assertThat(List.of(p.units(), p.sold(), p.reserved())).containsExactly(2, 3, 0);
        assertThat(p.profitBeforeMinor()).isNull();
        assertThat(p.profitAfterMinor()).isEqualTo(3 * 60_000L);
        assertThat(p.reasonNeeded()).isFalse();
        assertThat(of(mouse).getFirst().unitMinor()).as("a preview writes nothing").isNull();

        UUID key = key();
        SupplyOldPricesDone done = stock.apply(key, List.of(price(row, 40_000L)), null, p.token());
        assertThat(stock.apply(key, List.of(price(row, 40_000L)), null, p.token())).isEqualTo(done);
        assertThat(of(mouse)).singleElement().satisfies(r -> assertThat(r.unitMinor()).isEqualTo(40_000L));
        assertThat(stock.preview(List.of(price(of(mouse).getFirst(), 50_000L)))).satisfies(x -> {
            assertThat(x.profitBeforeMinor()).isEqualTo(3 * 60_000L);
            assertThat(x.profitAfterMinor()).isEqualTo(3 * 50_000L);
            assertThat(x.reasonNeeded()).isTrue();
        });
    }

    @Test
    void unitsWithAnotherKnownPriceStayAsTheyAre() {
        Product mouse = shown(100_000, 2, 3);
        cost(mouse, "MIN", 30_000L);
        List<SupplyOldGoods> rows = of(mouse);
        assertThat(rows).extracting(SupplyOldGoods::units).containsExactly(2, 3);
        write(null, price(rows.get(1), 45_000L));
        assertThat(of(mouse)).extracting(SupplyOldGoods::unitMinor).containsExactly(30_000L, 45_000L);
    }

    @Test
    void severalPricesAreWrittenTogetherOrNotAtAll() {
        Product mouse = shown(100_000, 2);
        Product pad = shown(50_000, 1);
        SupplyOldPrice first = price(of(mouse).getFirst(), 40_000L);
        SupplyOldPrice second = price(of(pad).getFirst(), 20_000L);
        String token = stock.preview(List.of(first, second)).token();
        cost(pad, "MIN", 19_000L);                                    // another admin was faster
        refused(SupplyError.LOT_CHANGED, () -> stock.apply(key(), List.of(first, second), null, token));
        assertThat(of(mouse).getFirst().unitMinor()).isNull();
        assertThat(of(pad).getFirst().unitMinor()).isEqualTo(19_000L);
    }

    @Test
    void moreUnitsThanWereSeenAreNotPricedByTheWay() {
        Product mouse = shown(100_000, 2);
        SupplyOldPrice seen = price(of(mouse).getFirst(), 40_000L);
        lots.sync(mouse.getId(), null, 5);
        refused(SupplyError.LOT_CHANGED, () -> stock.preview(List.of(seen)));
    }

    @Test
    void aKnownPriceAndNothingNeedAReason() {
        Product mouse = shown(100_000, 2);
        SupplyOldPrice free = price(of(mouse).getFirst(), 0L);
        String token = stock.preview(List.of(free)).token();
        refused(SupplyError.REASON_REQUIRED, () -> stock.apply(key(), List.of(free), " ", token));
        write("подарок поставщика", free);
        SupplyOldPrice unknown = price(of(mouse).getFirst(), null);
        refused(SupplyError.REASON_REQUIRED, () -> stock.apply(key(), List.of(unknown), null, null));
        write("на самом деле не знаем", unknown);
        assertThat(of(mouse).getFirst().unitMinor()).isNull();
    }

    @Test
    void whatWasNotSeenIsRefused() {
        Product mouse = shown(100_000, 2);
        SupplyOldPrice asked = price(of(mouse).getFirst(), 40_000L);
        String token = stock.preview(List.of(asked)).token();
        refused(SupplyError.PREVIEW_CHANGED, () -> stock.apply(key(), List.of(price(of(mouse).getFirst(), 41_000L)), null, token));
        refused(SupplyError.VALIDATION, () -> stock.preview(List.of()));
        refused(SupplyError.VALIDATION, () -> stock.preview(List.of(asked, asked)));
        refused(SupplyError.VALIDATION, () -> stock.preview(List.of(price(of(mouse).getFirst(), null))));
    }

    @Test
    void goodsOfASupplyAreNotOldStock() {
        Product mouse = shown(190_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "700.00"));
        long box = open(v);
        count(v, box, id(mouse), 2, null, 0);
        agree(v, box, id(mouse), Way.KEEP, null);
        post(v, box, true);
        assertThat(stockOf(mouse)).isEqualTo(2);
        assertThat(of(mouse)).isEmpty();
    }
}
