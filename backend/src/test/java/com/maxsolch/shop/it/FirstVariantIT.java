package com.maxsolch.shop.it;

import com.maxsolch.shop.catalog.app.AdminProductDto;
import com.maxsolch.shop.catalog.app.AdminProductService;
import com.maxsolch.shop.catalog.app.ProductUpsertRequest;
import com.maxsolch.shop.catalog.app.ProductUpsertRequest.VariantInput;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A product with units gets variants: the units and what they cost move to the first one, nothing appears or is lost. */
class FirstVariantIT extends AbstractMysqlIT {

    @Autowired
    AdminProductService form;

    private AdminProductDto save(Product p, VariantInput... variants) {
        return form.update(id(p), new ProductUpsertRequest(form.get(id(p)).title(), null, 10_000, null, null, null, null, List.of(variants),
                null, null, null, null, null, null, null, null, null, null, null, null));
    }

    /** What the lots say: variant or «-», units left, cost of one. */
    private List<String> lotsOf(Product p) {
        return jdbc.queryForList("""
                SELECT CONCAT(COALESCE(v.name, '-'), ':', l.qty_left, ':', COALESCE(l.unit_cost_minor, 0))
                FROM stock_lots l LEFT JOIN product_variants v ON v.id = l.variant_id WHERE l.product_id = ? ORDER BY l.id""", String.class, p.getId());
    }

    @Test
    void theFirstVariantTakesTheUnitsWithTheirCost() {
        Product p = product(10_000, 2, 3);
        jdbc.update("UPDATE stock_lots SET unit_cost_minor = 4500 WHERE product_id = ?", p.getId());

        AdminProductDto saved = save(p, new VariantInput(null, "L", null), new VariantInput(null, "M", null));

        assertThat(saved.stock()).isEqualTo(5);
        assertThat(saved.variants()).extracting(v -> v.name() + ":" + v.stock()).containsExactly("L:5", "M:0");
        assertThat(stockOf(p)).isEqualTo(5);
        assertThat(lotsOf(p)).containsExactly("L:2:4500", "L:3:4500");

        // Removing it would lose five units.
        assertThatThrownBy(() -> save(p, new VariantInput(null, "M", null))).isInstanceOf(DomainException.Conflict.class);
        assertThat(lotsOf(p)).containsExactly("L:2:4500", "L:3:4500");
        assertThat(save(p, new VariantInput(null, "L", null)).variants()).hasSize(1);
    }

    @Test
    void aQueueForTheProductItselfKeepsItWithoutVariants() {
        Product p = product(10_000);
        long user = 9_300_000L + (long) (Math.random() * 600_000);
        jdbc.update("INSERT INTO users (telegram_user_id, first_name) VALUES (?, ?)", user, "Ждёт");
        jdbc.update("INSERT INTO preorder_subscriptions (user_id, product_id, qty, status, source, created_at) VALUES (?, ?, 1, 'WAITING', 'MINIAPP', NOW())",
                user, p.getId());

        assertThatThrownBy(() -> save(p, new VariantInput(null, "L", null)))
                .isInstanceOf(DomainException.Conflict.class).hasMessageContaining("ждут покупатели");
        assertThat(form.get(id(p)).variants()).isEmpty();
    }
}
