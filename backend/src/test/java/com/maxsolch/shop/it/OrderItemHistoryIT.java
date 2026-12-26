package com.maxsolch.shop.it;

import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.order.app.Checkout;
import com.maxsolch.shop.order.app.CreateOrderCommand;
import com.maxsolch.shop.order.app.ItemHistoryDto;
import com.maxsolch.shop.order.app.OrderChange;
import com.maxsolch.shop.order.app.OrderEditing;
import com.maxsolch.shop.order.app.OrderItemSwap;
import com.maxsolch.shop.order.app.OrderItemSwap.NewGoods;
import com.maxsolch.shop.order.app.OrderItemSwap.Note;
import com.maxsolch.shop.order.app.OrderMerge;
import com.maxsolch.shop.order.app.OrderQueryService;
import com.maxsolch.shop.order.domain.ItemChangeReason;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** «Заменить» / «Убрать» on a real database: stock, lots, the journal rows and what both sides read back. */
class OrderItemHistoryIT extends AbstractMysqlIT {

    @Autowired
    Checkout checkout;
    @Autowired
    OrderItemSwap swap;
    @Autowired
    OrderEditing editing;
    @Autowired
    OrderMerge merge;
    @Autowired
    OrderQueryService queries;

    @Test
    void replace_movesStockAndLots_writesOneRow_andBothSidesReadIt() {
        Product a = product(65_000, 3);
        Product b = product(15_000, 1, 4);
        Order o = checkout.createOrder(checkout(9_201, "+380674440101", a, 1));
        Mockito.reset(sellerNotifier, customerNotifier);

        OrderChange r = swap.replace(o.getId(), itemOf(o, a), new NewGoods(id(b), null, 2),
                new Note(ItemChangeReason.OUT_OF_STOCK, true), "Максим");

        assertThat(stockOf(a)).isEqualTo(3);
        assertThat(lotsLeftOf(a)).isEqualTo(3);
        assertThat(stockOf(b)).isEqualTo(3);
        assertThat(lotsLeftOf(b)).isEqualTo(3);
        assertThat(longOf("total_minor", o.getId())).isEqualTo(30_000);
        assertThat(r.auditDetails()).contains(a.getTitle() + " → " + b.getTitle() + " ×2").contains("нет в наличии");
        assertThat(rows(o)).singleElement().satisfies(row -> {
            assertThat(row.get("kind")).isEqualTo("REPLACED");
            assertThat(row.get("after_item_id")).isEqualTo(itemOf(o, b));
            assertThat(row.get("total_before_minor")).isEqualTo(65_000L);
            assertThat(row.get("total_after_minor")).isEqualTo(30_000L);
        });
        verify(customerNotifier).notifyCustomerItemTaken(any(), any());

        ItemHistoryDto admin = queries.toDetail(o).itemHistory();
        assertThat(admin.initialTotalMinor()).isEqualTo(65_000);
        ItemHistoryDto.EntryDto entry = admin.groups().get(0).entries().get(0);
        assertThat(entry.title()).isEqualTo(a.getTitle());
        assertThat(entry.admin().name()).isEqualTo("Максим");
        ItemHistoryDto.EntryDto told = queries.toDetail(o, "uk").itemHistory().groups().get(0).entries().get(0);
        assertThat(told.admin()).isNull();
        assertThat(told.reason()).isEqualTo("OUT_OF_STOCK");
    }

    @Test
    void replace_withTooFewInStock_changesNothing() {
        Product a = product(10_000, 2);
        Product b = product(10_000, 1);
        Order o = checkout.createOrder(checkout(9_202, "+380674440102", a, 1));

        assertThatThrownBy(() -> swap.replace(o.getId(), itemOf(o, a), new NewGoods(id(b), null, 2), Note.NONE, "it"))
                .isInstanceOf(DomainException.BadRequest.class);
        assertThatThrownBy(() -> swap.replace(o.getId(), itemOf(o, a), new NewGoods(id(a), null, 1), Note.NONE, "it"))
                .isInstanceOf(DomainException.BadRequest.class);

        assertThatThrownBy(() -> swap.replace(o.getId(), itemOf(o, a), new NewGoods(id(a), id(b), 1), Note.NONE, "it"))
                .as("a variant id on goods without variants does not make them other goods")
                .isInstanceOf(DomainException.BadRequest.class);

        assertThat(stockOf(a)).isEqualTo(1);
        assertThat(stockOf(b)).isEqualTo(1);
        assertThat(rows(o)).isEmpty();
        assertThat(queries.toDetail(o).itemHistory()).isNull();
    }

    @Test
    void replace_thatWaitedForTheProduct_seesTheStockLeftAfterTheWait() throws Exception {
        Product a = product(10_000, 2);
        Product b = productWithVariant(1);
        byte[] variant = variantOf(b);
        Order o = checkout.createOrder(checkout(9_208, "+380674440108", a, 1));
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<OrderChange> waiting = tx.execute(s -> {
                products.findByIdForUpdate(b.getId());
                Future<OrderChange> f = pool.submit(() -> swap.replace(o.getId(), itemOf(o, a),
                        new NewGoods(id(b), UuidUtil.toString(variant), 1), Note.NONE, "it"));
                pause(1_500); // it has read its order and stands at the lock of the product
                assertThat(f.isDone()).isFalse();
                jdbc.update("UPDATE product_variants SET stock = 0 WHERE id = ?", (Object) variant);
                lots.sync(b.getId(), variant, 0);
                return f;
            });
            assertThatThrownBy(() -> waiting.get(30, TimeUnit.SECONDS)).hasCauseInstanceOf(DomainException.BadRequest.class);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT stock FROM product_variants WHERE id = ?", Integer.class, (Object) variant)).isZero();
        assertThat(lotsLeftOf(b)).isZero();
        assertThat(stockOf(a)).isEqualTo(1);
        assertThat(rows(o)).isEmpty();
    }

    private Product productWithVariant(int stock) {
        Product p = product(10_000);
        return tx.execute(s -> {
            Product managed = products.findById(p.getId()).orElseThrow();
            ProductVariant v = new ProductVariant();
            v.attachTo(managed);
            v.rename("White");
            managed.getVariants().add(v);
            Product saved = products.saveAndFlush(managed);
            byte[] id = saved.getVariants().get(0).getId();
            jdbc.update("UPDATE product_variants SET stock = ? WHERE id = ?", stock, id);
            lots.sync(saved.getId(), id, stock);
            return saved;
        });
    }

    private byte[] variantOf(Product p) {
        return jdbc.queryForObject("SELECT id FROM product_variants WHERE product_id = ?", byte[].class, (Object) p.getId());
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void addedThenOldRemoved_canBeMarkedAsAReplacement() {
        Product a = product(10_000, 2);
        Product b = product(12_000, 2);
        Order o = checkout.createOrder(checkout(9_203, "+380674440103", a, 1));
        editing.addItem(o.getId(), id(b), null, 1, false, false, "it");
        long lineB = itemOf(o, b);
        assertThat(queries.toDetail(o).itemHistory().recentlyAddedIds()).containsExactly(lineB);
        assertThatThrownBy(() -> swap.remove(o.getId(), lineB, lineB, Note.NONE, "it"))
                .isInstanceOf(DomainException.BadRequest.class);
        Mockito.reset(customerNotifier);

        swap.remove(o.getId(), itemOf(o, a), lineB, new Note(ItemChangeReason.MISTAKE, false), "it");

        assertThat(rows(o)).extracting(r -> r.get("kind")).containsExactly("ADDED", "REPLACED");
        ItemHistoryDto told = queries.toDetail(o, "ru").itemHistory();
        assertThat(told.groups()).singleElement().satisfies(g -> {
            assertThat(g.itemId()).isEqualTo(lineB);
            assertThat(g.entries()).singleElement().satisfies(e -> {
                assertThat(e.title()).isEqualTo(a.getTitle());
                assertThat(e.reason()).as("a mistake of the shop is not the customer's business").isNull();
            });
        });
        assertThat(told.initialTotalMinor()).isEqualTo(10_000);
        verify(customerNotifier, never()).notifyCustomerItemTaken(any(), any());
    }

    @Test
    void merge_writesWhereTheLinesCameFrom_andTheTotalsStayContinuous() {
        Product a = product(10_000, 5);
        Product b = product(20_000, 5);
        Order target = checkout.createOrder(checkout(9_204, "+380674440104", a, 1));
        Order source = checkout.createOrder(new CreateOrderCommand(null, 9_204L, "it_user",
                List.of(new CreateOrderCommand.Line(id(a), null, 1), new CreateOrderCommand.Line(id(b), null, 1)),
                "IT Покупатель", "+380674440104", null, null, "PICKUP", null, null, null, null, paymentOptionId));

        merge.merge(target.getId(), source.getId(), false, false, null, "it");

        assertThat(rows(target)).hasSize(2).allSatisfy(r -> {
            assertThat(r.get("kind")).isEqualTo("MERGED_IN");
            assertThat((byte[]) r.get("from_order_id")).isEqualTo(source.getId());
            assertThat(r.get("after_item_id")).isNotNull();
        });
        ItemHistoryDto admin = queries.toDetail(target).itemHistory();
        assertThat(admin.groups()).hasSize(2);
        assertThat(admin.initialTotalMinor()).isEqualTo(10_000);
        assertThat(rows(source)).isEmpty();
    }

    @Test
    void quantity_isRecordedOnce_andTheSameQuantityIsNot() {
        Product a = product(10_000, 5);
        Order o = checkout.createOrder(checkout(9_205, "+380674440105", a, 1));

        editing.changeItemQuantity(o.getId(), itemOf(o, a), 3, false, "it");
        editing.changeItemQuantity(o.getId(), itemOf(o, a), 3, false, "it");

        assertThat(rows(o)).hasSize(1);
        ItemHistoryDto.EntryDto e = queries.toDetail(o).itemHistory().groups().get(0).entries().get(0);
        assertThat(e.fromQuantity()).isEqualTo(1);
        assertThat(e.quantity()).isEqualTo(3);
    }

    @Test
    void prizeOfASealedCase_leavesWithoutAWordToTheCustomer() {
        Product a = product(10_000, 5);
        Product prize = product(5_000, 5);
        Order o = orderWithSealedPrize(9_206, a, prize);
        Mockito.reset(customerNotifier);

        swap.remove(o.getId(), itemOf(o, prize), null, new Note(ItemChangeReason.OUT_OF_STOCK, true), "it");

        assertThat(rows(o)).extracting(r -> r.get("kind")).containsExactly("REMOVED");
        verify(customerNotifier, never()).notifyCustomerItemTaken(any(), any());
        ItemHistoryDto told = queries.toDetail(o, "uk").itemHistory();
        assertThat(String.valueOf(told)).as("neither the title nor a hint").doesNotContain("REMOVED");
        assertThat(queries.toDetail(o).itemHistory().groups()).isNotEmpty();
    }

    @Test
    void prizeOfACase_isNotReplaceable() {
        Product a = product(10_000, 5);
        Product prize = product(5_000, 5);
        Order o = orderWithSealedPrize(9_207, a, prize);

        assertThatThrownBy(() -> swap.replace(o.getId(), itemOf(o, prize), new NewGoods(id(a), null, 1), Note.NONE, "it"))
                .isInstanceOf(DomainException.BadRequest.class);

        assertThat(stockOf(prize)).isEqualTo(4);
        assertThat(rows(o)).isEmpty();
    }

    /** The gift is put in by the admin and then marked as the prize of a sealed case. */
    private Order orderWithSealedPrize(long tg, Product a, Product prize) {
        Order o = checkout.createOrder(checkout(tg, "+38067444" + tg, a, 1));
        editing.addItem(o.getId(), id(prize), null, 1, true, false, "it");
        jdbc.update("UPDATE order_items SET auto_gift = TRUE, case_rarity = 'COMMON' WHERE id = ?", itemOf(o, prize));
        jdbc.update("DELETE FROM order_item_changes WHERE order_id = ?", (Object) o.getId()); // it is there from the checkout
        jdbc.update("UPDATE orders SET gift_case_status = 'SEALED' WHERE id = ?", (Object) o.getId());
        return o;
    }

    private long itemOf(Order o, Product p) {
        Long id = jdbc.queryForObject("SELECT MAX(id) FROM order_items WHERE order_id = ? AND product_id = ?", Long.class,
                o.getId(), p.getId());
        return id == null ? -1 : id;
    }

    private List<Map<String, Object>> rows(Order o) {
        return jdbc.queryForList("SELECT * FROM order_item_changes WHERE order_id = ? ORDER BY id", (Object) o.getId());
    }
}
