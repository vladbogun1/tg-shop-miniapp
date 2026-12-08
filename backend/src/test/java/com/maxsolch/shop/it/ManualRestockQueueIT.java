package com.maxsolch.shop.it;

import com.maxsolch.shop.catalog.app.ProductQuickEdit;
import com.maxsolch.shop.catalog.app.ProductQuickEditRequest;
import com.maxsolch.shop.catalog.app.ProductStock.StockSource;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Units added by hand («Приход на склад» in the list's quick edit) reach the people waiting in the pre-order queue
 * as holds, the same transaction that changes the stock; units taken by hand give back the holds the shelf no
 * longer covers; a raise without a source changes nothing, the queue included.
 */
class ManualRestockQueueIT extends AbstractMysqlIT {

    @Autowired
    ProductQuickEdit quick;

    private static long nextUser = 9_300_000L + (long) (Math.random() * 600_000);

    /** A WAITING place in the product's queue, {@code minutesAgo} old (the queue goes oldest first). */
    private long waiting(Product p, int minutesAgo) {
        long user = nextUser++;
        jdbc.update("INSERT INTO users (telegram_user_id, first_name) VALUES (?, ?)", user, "Ждёт");
        jdbc.update("INSERT INTO preorder_subscriptions (user_id, product_id, qty, status, source, created_at) VALUES (?, ?, 1, 'WAITING', 'MINIAPP', ?)",
                user, p.getId(), Timestamp.from(Instant.now().minusSeconds(60L * minutesAgo)));
        return user;
    }

    private String statusOf(Product p, long user) {
        return jdbc.queryForObject("SELECT CONCAT(status, ':', held_qty) FROM preorder_subscriptions WHERE product_id = ? AND user_id = ?",
                String.class, p.getId(), user);
    }

    private static ProductQuickEditRequest stock(int to, int from, String reason, StockSource source) {
        return new ProductQuickEditRequest(null, null, to, from, reason, null, source);
    }

    @Test
    void aHandRaiseHoldsTheUnitsForTheFirstInTheQueue() {
        Product p = product(10_000);
        long first = waiting(p, 30);
        long second = waiting(p, 10);

        quick.apply(id(p), stock(1, 0, null, new StockSource("NEW", 1, 4_000L, 500L, null)));

        assertThat(stockOf(p)).isEqualTo(1);
        assertThat(statusOf(p, first)).isEqualTo("HELD:1");
        assertThat(statusOf(p, second)).isEqualTo("WAITING:0");
        assertThat(jdbc.queryForObject("SELECT unit_cost_minor FROM stock_lots WHERE product_id = ? ORDER BY id DESC LIMIT 1",
                Long.class, p.getId())).isEqualTo(4_500L);
    }

    @Test
    void aHandDropGivesBackTheLatestHoldTheShelfNoLongerCovers() {
        Product p = product(10_000);
        long first = waiting(p, 30);
        long second = waiting(p, 10);
        quick.apply(id(p), stock(2, 0, null, new StockSource("NEW", 2, 4_000L, null, null)));
        assertThat(List.of(statusOf(p, first), statusOf(p, second))).containsExactly("HELD:1", "HELD:1");

        quick.apply(id(p), stock(1, 2, "DEFECT", null));

        assertThat(statusOf(p, first)).isEqualTo("HELD:1");
        assertThat(statusOf(p, second)).isEqualTo("WAITING:0");
    }

    @Test
    void aRaiseWithoutASourceIsRefusedAndTheQueueKeepsWaiting() {
        Product p = product(10_000);
        long first = waiting(p, 30);

        assertThatThrownBy(() -> quick.apply(id(p), stock(1, 0, null, null))).isInstanceOf(DomainException.class);

        assertThat(stockOf(p)).isZero();
        assertThat(statusOf(p, first)).isEqualTo("WAITING:0");
    }
}
