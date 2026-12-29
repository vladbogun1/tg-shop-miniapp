package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.CatalogDirectory;
import com.maxsolch.shop.catalog.app.ProductShelf.Lack;
import com.maxsolch.shop.catalog.domain.Category;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductImage;
import com.maxsolch.shop.catalog.domain.ShelfPlan;
import com.maxsolch.shop.catalog.infra.CategoryRepository;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.SupplyCancelViews.SupplyQueueAction;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfAction;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfCard;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfPreview;
import com.maxsolch.shop.procurement.app.SupplyShelfViews.SupplyShelfRefusal;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyStep;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Customers see the goods of a supply only by a decision, and only complete cards. */
class SupplyShowingIT extends AbstractSupplyReceivingIT {

    @Autowired
    SupplyShowing showing;
    @Autowired
    SupplyTakingBack takingBack;
    @Autowired
    CatalogDirectory directory;
    @Autowired
    CategoryRepository categories;

    /** Hidden, with all a card is shown with. */
    private Product ready(long price, int... lots) {
        Category section = new Category();
        section.setName("Витрина");
        section.setSlug("it-shelf-" + UUID.randomUUID());
        byte[] category = categories.save(section).getId();
        String specs = directory.load().missingRequired(UuidUtil.toString(category), null).stream().map(k -> "\"" + k + "\":\"x\"")
                .collect(Collectors.joining(",", "{", "}"));
        Product p = product(price, lots);
        jdbc.update("UPDATE products SET active = FALSE WHERE id = ?", (Object) p.getId());
        return tx.execute(s -> {
            Product managed = products.findById(p.getId()).orElseThrow();
            managed.categorize(category);
            managed.changeSpecs(specs);
            ProductImage img = new ProductImage();
            img.setProduct(managed);
            img.setUrl("products/it.jpg");
            managed.getImages().add(img);
            return products.saveAndFlush(managed);
        });
    }

    private static List<UUID> ids(Product... p) {
        return Stream.of(p).map(x -> UUID.fromString(id(x))).toList();
    }

    private SupplyMutation act(SupplyView v, SupplyShelfAction action, SupplyQueueAction queue, String reason, Product... p) {
        return showing.apply(id(v), key(), version(v), ids(p), action, queue, reason, showing.preview(id(v), ids(p), action).token());
    }

    private SupplyShelfCard card(SupplyView v, Product p) {
        return showing.cards(id(v)).stream().filter(c -> c.productId().equals(id(p))).findFirst().orElseThrow();
    }

    private boolean inShop(Product p) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT active FROM products WHERE id = ?", Boolean.class, (Object) p.getId()));
    }

    private long receive(SupplyView v, Product p, Way way, Long price) {
        long box = open(v);
        count(v, box, id(p), 1, null, 0);
        agree(v, box, id(p), way, price);
        post(v, box, true);
        return box;
    }

    @Test
    void toReceiveGoodsShowsNothing() {
        Product p = ready(190_000);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        receive(v, p, Way.KEEP, null);
        assertThat(inShop(p)).isFalse();
        assertThat(card(v, p).plan()).isNull();
        assertThat(queries.one(id(v)).nextAction()).isEqualTo(SupplyStep.PUBLISH);
        act(v, SupplyShelfAction.KEEP_HIDDEN, null, "для витрины", p);
        assertThat(queries.one(id(v)).nextAction()).isEqualTo(SupplyStep.NOTHING);
        set(queries.one(id(v)), SupplyEdit.FREIGHT, "supply", "WAITING", "FREE");
        assertThat(queries.one(id(v)).nextAction()).isEqualTo(SupplyStep.ENTER_FREIGHT);

        clearInvocations(site);
        act(v, SupplyShelfAction.SHOW, null, null, p);
        assertThat(inShop(p)).isTrue();
        verify(site, atLeastOnce()).allChanged();
        assertThat(jdbc.queryForList("SELECT details FROM admin_audit_log WHERE action = 'PRODUCT_ACTIVE' AND entity_id = ?", String.class, id(p)))
                .singleElement().asString().contains("показан", String.valueOf(id(v)));
    }

    @Test
    void aCardIsShownWhenTheGoodsComeAndHiddenAgainWhenTheyAreTakenBack() {
        Product p = ready(190_000);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        act(v, SupplyShelfAction.LATER, null, null, p);
        assertThat(inShop(p)).isFalse();
        assertThat(card(v, p).plan().state()).isEqualTo(ShelfPlan.State.LATER);
        assertThat(card(v, p).refused()).containsEntry(SupplyShelfAction.LATER, SupplyShelfRefusal.ALREADY).doesNotContainKey(SupplyShelfAction.UNDECIDED);

        long box = receive(v, p, Way.KEEP, null);
        assertThat(inShop(p)).isTrue();
        assertThat(boxes.result(id(v), box).rows()).singleElement().satisfies(r -> assertThat(r.shown()).isTrue());
        assertThat(card(v, p).plan().state()).isEqualTo(ShelfPlan.State.SHOWN);

        takingBack.box(id(v), box, key(), version(v), "не та коробка");
        assertThat(inShop(p)).isFalse();
        assertThat(card(v, p).plan().state()).isEqualTo(ShelfPlan.State.LATER);

        receive(v, p, Way.KEEP, null);
        assertThat(inShop(p)).isTrue();
    }

    @Test
    void anIncompleteCardIsNotShownEvenWhenItWasPlanned() {
        Product p = product(190_000);
        jdbc.update("UPDATE products SET active = FALSE WHERE id = ?", (Object) p.getId());
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        act(v, SupplyShelfAction.LATER, null, null, p);
        receive(v, p, Way.KEEP, null);

        assertThat(inShop(p)).isFalse();
        assertThat(card(v, p).missing()).contains(Lack.CATEGORY, Lack.PHOTO);
        SupplyShelfPreview seen = showing.preview(id(v), ids(p), SupplyShelfAction.SHOW);
        assertThat(seen.token()).isNull();
        assertThat(seen.cards().getFirst().refused()).containsEntry(SupplyShelfAction.SHOW, SupplyShelfRefusal.INCOMPLETE);
    }

    @Test
    void theChosenCardsAreShownAllOrNone() {
        Product whole = ready(190_000);
        Product bare = product(190_000);
        jdbc.update("UPDATE products SET active = FALSE WHERE id = ?", (Object) bare.getId());
        SupplyView v = expected(new Bought(id(whole), 1, "500.00"), new Bought(id(bare), 1, "500.00"));

        assertThat(showing.preview(id(v), ids(whole, bare), SupplyShelfAction.SHOW).token()).isNull();
        refused(SupplyError.PREVIEW_CHANGED, () -> act(v, SupplyShelfAction.SHOW, null, null, whole, bare));
        assertThat(inShop(whole)).isFalse();
        refused(SupplyError.VALIDATION, () -> showing.preview(id(v), ids(product(100_000)), SupplyShelfAction.SHOW));
        refused(SupplyError.VALIDATION, () -> showing.preview(id(v), List.of(), SupplyShelfAction.SHOW));
    }

    @Test
    void aCardThatChangedSinceIsLookedAtAgain() {
        Product p = ready(190_000);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        String token = showing.preview(id(v), ids(p), SupplyShelfAction.SHOW).token();
        jdbc.update("UPDATE products SET price_minor = 0 WHERE id = ?", (Object) p.getId());
        clearInvocations(site);

        refused(SupplyError.PREVIEW_CHANGED, () -> showing.apply(id(v), key(), version(v), ids(p), SupplyShelfAction.SHOW, null, null, token));
        assertThat(inShop(p)).isFalse();
        verify(site, never()).allChanged();
    }

    @Test
    void goodsPeopleWaitForAreHiddenOnlyWithAWordToThem() {
        Product p = ready(190_000);
        jdbc.update("UPDATE products SET active = TRUE WHERE id = ?", (Object) p.getId());
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        long user = waiting(p);

        SupplyShelfPreview seen = showing.preview(id(v), ids(p), SupplyShelfAction.HIDE);
        assertThat(seen.people()).isEqualTo(1);
        assertThat(seen.choices()).containsExactly(SupplyQueueAction.CLOSE);
        refused(SupplyError.QUEUE_CHOICE_REQUIRED, () -> act(v, SupplyShelfAction.HIDE, null, null, p));
        refused(SupplyError.QUEUE_CHOICE_REQUIRED, () -> act(v, SupplyShelfAction.HIDE, SupplyQueueAction.KEEP, null, p));
        assertThat(inShop(p)).isTrue();
        assertThat(placeOf(user)).startsWith("WAITING");

        act(v, SupplyShelfAction.HIDE, SupplyQueueAction.CLOSE, null, p);
        assertThat(inShop(p)).isFalse();
        assertThat(placeOf(user)).doesNotStartWith("WAITING");
    }

    @Test
    void toKeepACardHiddenNeedsAReasonAndHoldsUntilItIsTakenBackOrShown() {
        Product p = ready(190_000);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        refused(SupplyError.REASON_REQUIRED, () -> act(v, SupplyShelfAction.KEEP_HIDDEN, null, " ", p));
        act(v, SupplyShelfAction.KEEP_HIDDEN, null, "себе", p);
        assertThat(card(v, p).plan().reason()).isEqualTo("себе");
        receive(v, p, Way.KEEP, null);
        assertThat(inShop(p)).isFalse();

        act(v, SupplyShelfAction.UNDECIDED, null, null, p);
        assertThat(card(v, p).plan()).isNull();
        assertThat(card(v, p).refused()).containsEntry(SupplyShelfAction.UNDECIDED, SupplyShelfRefusal.NOT_DECIDED)
                .containsEntry(SupplyShelfAction.LATER, SupplyShelfRefusal.NOTHING_COMES);
        act(v, SupplyShelfAction.KEEP_HIDDEN, null, "себе", p);
        act(v, SupplyShelfAction.SHOW, null, null, p);
        assertThat(card(v, p).plan()).isNull();
    }

    @Test
    void aCardShownByHandLosesItsPriceOnlyWithItsPlace() {
        Product p = ready(0);
        SupplyView v = expected(new Bought(id(p), 1, "500.00"));
        long box = receive(v, p, Way.MANUAL, 150_000L);
        act(v, SupplyShelfAction.SHOW, null, null, p);
        takingBack.box(id(v), box, key(), version(v), "не та коробка");
        assertThat(inShop(p)).isFalse();
        assertThat(priceOf(p)).isZero();

        long again = receive(v, p, Way.MANUAL, 150_000L);
        act(v, SupplyShelfAction.SHOW, null, null, p);
        waiting(p);
        takingBack.box(id(v), again, key(), version(v), "не та коробка");
        assertThat(inShop(p)).isTrue();
        assertThat(priceOf(p)).isEqualTo(150_000);
    }
}
