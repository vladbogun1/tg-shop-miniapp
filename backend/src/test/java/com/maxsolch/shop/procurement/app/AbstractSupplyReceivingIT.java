package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionPreview;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrection;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.error.ErrorCode;
import com.maxsolch.shop.platform.security.AdminAccess;
import com.maxsolch.shop.platform.security.AuthPrincipal;
import com.maxsolch.shop.platform.security.Role;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyCount;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptRow;
import com.maxsolch.shop.procurement.app.SupplyEdits.EditCommand;
import com.maxsolch.shop.procurement.app.SupplyEdits.NewLine;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import com.maxsolch.shop.procurement.domain.receiving.ReceiptPlan.State;
import com.maxsolch.shop.site.app.SiteRevalidator;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/** A checked order and the steps a person takes with its boxes. */
abstract class AbstractSupplyReceivingIT extends AbstractMysqlIT {

    protected static final long FINANCE = 8_400_001L;
    protected static final long OTHER = 8_400_002L;
    private static long nextUser = 9_950_000L + (long) (Math.random() * 40_000);

    @Autowired
    protected Supplies supplies;
    @Autowired
    protected SupplyEdits edits;
    @Autowired
    protected SupplyQueries queries;
    @Autowired
    protected SupplyFixing fixing;
    @Autowired
    protected SupplyBoxes boxes;
    @Autowired
    protected SupplyReceiving receiving;
    @MockitoBean
    protected AdminAccess rights;
    @MockitoBean
    protected SiteRevalidator site;

    @BeforeEach
    void setUp() {
        when(rights.canSeeFinance(anyLong())).thenAnswer(c -> c.<Long>getArgument(0) == FINANCE);
        as(FINANCE);
    }

    @AfterEach
    void nobody() {
        SecurityContextHolder.clearContext();
    }

    protected static void as(long admin) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new AuthPrincipal(admin, Role.ADMIN), null, List.of()));
    }

    protected static UUID key() {
        return UUID.randomUUID();
    }

    protected static void refused(ErrorCode with, ThrowingCallable what) {
        assertThat(catchThrowable(what)).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.errorCode()).isEqualTo(with));
    }

    protected static long id(SupplyView v) {
        return Long.parseLong(v.id());
    }

    protected long version(SupplyView v) {
        return queries.one(id(v)).version();
    }

    /** @param unit what one costs, UAH */
    protected record Bought(String goods, int qty, String unit) {
    }

    protected SupplyView set(SupplyView seen, SupplyEdit field, String target, String value, String expected) {
        edits.edit(id(seen), key(), seen.version(), new EditCommand(field, target, value, expected));
        return queries.one(id(seen));
    }

    protected SupplyView expected(Bought... goods) {
        SupplyView v = null;
        BigDecimal total = BigDecimal.ZERO;
        for (Bought b : goods) {
            NewLine l = new NewLine(v == null ? null : v.orders().getFirst().id(), "Товар " + key().toString().replaceAll("[-0-9]", ""), null, String.valueOf(b.qty()), null, b.goods());
            v = queries.one(v == null ? Long.parseLong(supplies.byHand(key(), l).id())
                    : Long.parseLong(edits.addLine(id(v), key(), v.version(), l).id()));
            total = total.add(new BigDecimal(b.unit()).multiply(BigDecimal.valueOf(b.qty())));
        }
        v = set(v, SupplyEdit.CURRENCY, v.orders().getFirst().id(), "UAH", v.orders().getFirst().fields().get(SupplyEdit.CURRENCY));
        for (int i = 0; i < goods.length; i++) {
            v = set(v, SupplyEdit.UNIT, v.orders().getFirst().positions().get(i).id(), goods[i].unit(), "");
        }
        v = set(v, SupplyEdit.TOTAL, v.orders().getFirst().id(), total.toPlainString(), "");
        v = set(v, SupplyEdit.FREIGHT, "supply", "FREE", "");
        assertThat(v.blockers()).as("%s", v.questions()).isEmpty();
        fixing.fix(id(v), key(), v.version());
        return queries.one(id(v));
    }

    protected long open(SupplyView v) {
        boxes.open(id(v), key(), version(v), null);
        return Long.parseLong(queries.one(id(v)).boxes().getLast().id());
    }

    protected void count(SupplyView v, long box, String goods, Integer counted, Integer again, int damaged) {
        count(v, box, counted(goods, counted, again, damaged, said(v, box, goods)));
    }

    protected void count(SupplyView v, long box, SupplyCount c) {
        boxes.count(id(v), box, key(), version(v), c);
    }

    protected static SupplyCount counted(String goods, Integer counted, Integer again, int damaged, String expected) {
        return new SupplyCount(goods, goods.startsWith("?") ? "Незнакомая вещь" : null, counted, again, damaged, null, expected);
    }

    protected String said(SupplyView v, long box, String goods) {
        return boxes.sheet(id(v), box).rows().stream().filter(r -> r.goods().equals(goods)).findFirst().map(r -> r.said()).orElse("");
    }

    protected void agree(SupplyView v, long box, String goods, Way way, Long price) {
        receiving.confirmPrice(id(v), box, key(), version(v), new SupplyPriceChoice(goods, way, price, row(v, box, goods).price().seen()));
    }

    protected SupplyReceiptRow row(SupplyView v, long box, String goods) {
        return receiving.compare(id(v), box, true).rows().stream().filter(r -> r.goods().equals(goods)).findFirst().orElseThrow();
    }

    protected SupplyMutation post(SupplyView v, long box, boolean finished) {
        return receiving.post(id(v), box, key(), version(v), receiving.compare(id(v), box, finished).token(), finished);
    }

    protected SupplyBox.State state(long box) {
        return SupplyBox.State.valueOf(jdbc.queryForObject("SELECT state FROM supply_boxes WHERE id = ?", String.class, box));
    }

    protected Map<String, Object> batch(SupplyView v) {
        return jdbc.queryForMap("SELECT b.* FROM preorder_batches b JOIN supplies s ON s.batch_id = b.id WHERE s.id = ?", id(v));
    }

    protected long priceOf(Product p) {
        return jdbc.queryForObject("SELECT price_minor FROM products WHERE id = ?", Long.class, (Object) p.getId());
    }

    protected Product shown(long price, int... lots) {
        Product p = product(price, lots);
        jdbc.update("UPDATE products SET active = TRUE WHERE id = ?", (Object) p.getId());
        return p;
    }

    protected long waiting(Product p) {
        long user = nextUser++;
        jdbc.update("INSERT INTO users (telegram_user_id, first_name) VALUES (?, ?)", user, "Ждёт");
        jdbc.update("INSERT INTO preorder_subscriptions (user_id, product_id, qty, status, source, created_at) VALUES (?, ?, 1, 'WAITING', 'MINIAPP', ?)",
                user, p.getId(), Timestamp.from(Instant.now().minusSeconds(60)));
        return user;
    }

    protected String placeOf(long user) {
        return jdbc.queryForObject("SELECT CONCAT(status, ':', held_qty) FROM preorder_subscriptions WHERE user_id = ?", String.class, user);
    }

    protected Product withVariants(String... names) {
        Product p = shown(190_000);
        return tx.execute(s -> {
            Product managed = products.findById(p.getId()).orElseThrow();
            for (String name : names) {
                ProductVariant v = new ProductVariant();
                v.attachTo(managed);
                v.rename(name);
                managed.getVariants().add(v);
            }
            return products.saveAndFlush(managed);
        });
    }

    protected String variant(Product p, String name) {
        return jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM product_variants WHERE product_id = ? AND name = ?", String.class, p.getId(), name);
    }

    /** The correction with the price that was asked for. */
    static SupplyCorrection priced(SupplyCorrection c, SupplyCorrectionPreview p, Way way, Long price) {
        return new SupplyCorrection(c.kind(), c.lineId(), c.documentId(), c.unitMinor(), c.currency(), c.rate(), c.units(), c.goods(), c.instead(), c.sales(), c.reason(),
                new SupplyPriceChoice(p.rows().getFirst().goods(), way, price, p.price().seen()));
    }
}
