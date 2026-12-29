package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.procurement.app.SupplyStarting.SupplyWish;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPosition;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** A draft made of goods the shop knows already. */
class SupplyStartingIT extends AbstractSupplyReceivingIT {

    @Autowired
    private SupplyStarting starting;
    @Autowired
    private SupplySuppliers suppliers;
    @Autowired
    private SupplyCancelling cancelling;

    private SupplyView made(SupplyMutation m) {
        return queries.one(Long.parseLong(m.id()));
    }

    private static List<SupplyPosition> positions(SupplyView v) {
        return v.orders().stream().flatMap(o -> o.positions().stream()).toList();
    }

    private static SupplyWish wish(Product p, int qty) {
        return new SupplyWish(UUID.fromString(id(p)), null, qty);
    }

    @Test
    void theWantedGoodsBecomeOneOrderWithoutAPrice() {
        Product mouse = shown(15_000);
        Product pad = shown(9_000);
        UUID key = key();
        SupplyMutation first = starting.withGoods(key, List.of(wish(mouse, 3), wish(pad, 1)));
        assertThat(starting.withGoods(key, List.of(wish(mouse, 3), wish(pad, 1)))).isEqualTo(first);

        SupplyView v = made(first);
        assertThat(v.phase()).isEqualTo(Supply.Phase.REVIEW);
        assertThat(v.orders()).hasSize(1);
        assertThat(positions(v)).extracting(p -> p.card().productId()).containsExactly(id(mouse), id(pad));
        assertThat(positions(v)).extracting(SupplyPosition::qty).containsExactly(3, 1);
        assertThat(positions(v)).extracting(p -> p.price().unitMinor()).containsOnlyNulls();
        assertThat(v.blockers()).isNotEmpty();
        assertThat(v.questions()).extracting(SupplyViews.SupplyAsk::reason).contains("Цена ещё не вписана.", "Валюта ещё не указана.").noneMatch(r -> r != null && r.contains("прочита"));
    }

    @Test
    void whatIsNotSoldOrNotANumberIsRefused() {
        Product mouse = shown(15_000);
        refused(SupplyError.VALIDATION, () -> starting.withGoods(key(), List.of()));
        refused(SupplyError.BAD_QUANTITY, () -> starting.withGoods(key(), List.of(wish(mouse, 0))));
        refused(SupplyError.PRODUCT_GONE, () -> starting.withGoods(key(), List.of(new SupplyWish(UUID.randomUUID(), null, 1))));
        refused(SupplyError.PRODUCT_GONE, () -> starting.withGoods(key(), List.of(new SupplyWish(UUID.fromString(id(mouse)), UUID.randomUUID(), 1))));
    }

    @Test
    void aCopyBringsTheGoodsAndTheSupplierButNothingOfWhatHappened() {
        Product mouse = shown(15_000);
        Product pad = shown(15_000);
        SupplyView v = expected(new Bought(id(mouse), 2, "50"), new Bought(id(pad), 1, "40"));
        long box = open(v);
        count(v, box, id(mouse), 2, null, 0);
        count(v, box, id(pad), 1, null, 0);
        agree(v, box, id(mouse), Way.KEEP, null);
        agree(v, box, id(pad), Way.KEEP, null);
        post(v, box, true);
        int stock = stockOf(mouse);

        // the person who may not see the money copies it all the same
        as(OTHER);
        SupplyView copy = made(starting.copy(id(v), key()));
        as(FINANCE);
        copy = queries.one(id(copy));
        assertThat(copy.id()).isNotEqualTo(v.id());
        assertThat(copy.phase()).isEqualTo(Supply.Phase.REVIEW);
        assertThat(copy.boxes()).isEmpty();
        assertThat(positions(copy)).extracting(p -> p.card().productId()).containsExactly(id(mouse), id(pad));
        assertThat(positions(copy)).extracting(SupplyPosition::qty).containsExactly(2, 1);
        assertThat(positions(copy)).extracting(SupplyPosition::received).containsOnly(0);
        assertThat(positions(copy)).extracting(p -> p.price().unitMinor()).containsOnlyNulls();
        assertThat(copy.orders().getFirst().fields().get(SupplyEdit.TOTAL)).isEmpty();
        assertThat(stockOf(mouse)).isEqualTo(stock);
    }

    @Test
    void aCancelledSupplyIsOrderedAgain() {
        Product mouse = shown(15_000);
        SupplyView v = expected(new Bought(id(mouse), 4, "50"));
        cancelling.cancel(id(v), key(), version(v), List.of(), null, false, "поставщик не отправил", cancelling.preview(id(v), List.of()).token());
        assertThat(queries.one(id(v)).phase()).isEqualTo(Supply.Phase.CANCELLED);

        SupplyView copy = made(starting.copy(id(v), key()));
        assertThat(positions(copy)).extracting(p -> p.card().productId()).containsExactly(id(mouse));
        assertThat(positions(copy)).extracting(SupplyPosition::qty).containsExactly(4);
        assertThat(positions(copy)).extracting(SupplyPosition::closed).containsOnly(0);
        assertThat(queries.one(id(v)).phase()).isEqualTo(Supply.Phase.CANCELLED);
    }

    @Test
    void theSupplierGoesWithTheCopyAndWhatIsGoneFromTheShopIsAskedAgain() {
        Product mouse = shown(15_000);
        SupplyView v = made(starting.withGoods(key(), List.of(wish(mouse, 2))));
        String seller = suppliers.create(key(), "Поставщик " + key(), null).id();
        v = set(v, SupplyEdit.SUPPLIER, v.orders().getFirst().id(), seller, "");
        assertThat(made(starting.copy(id(v), key())).orders().getFirst().fields()).containsEntry(SupplyEdit.SUPPLIER, seller);

        supplies.delete(id(v), key(), v.version());
        long gone = id(v);
        refused(SupplyError.NOT_FOUND, () -> starting.copy(gone, key()));
    }
}
