package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.domain.CatalogError;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.inventory.domain.InventoryError;
import com.maxsolch.shop.procurement.app.ShelfFixing.ShelfFix;
import com.maxsolch.shop.procurement.app.ShelfFixing.ShelfFixRequest;
import com.maxsolch.shop.procurement.app.ShelfFixing.ShelfFixed;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.ProcurementError;
import com.maxsolch.shop.procurement.domain.receiving.PriceChecks.Way;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The stock of a card put right after the shelf was counted. */
class ShelfFixingIT extends AbstractSupplyReceivingIT {

    @Autowired
    private ShelfFixing shelf;
    @Autowired
    private StockLotCosting costs;

    private ShelfFixed fix(Product p, ShelfFix what, int units, int seen) {
        return shelf.fix(UUID.fromString(id(p)), new ShelfFixRequest(null, what, units, null, seen));
    }

    private Map<String, Object> lastLot(Product p) {
        return jdbc.queryForMap("SELECT kind, qty_in, unit_cost_minor cost, unit_extra_minor extra, cost_guessed guessed FROM stock_lots WHERE product_id = ? ORDER BY id DESC LIMIT 1",
                (Object) p.getId());
    }

    private Map<String, Object> writeoff(Product p) {
        return jdbc.queryForMap("SELECT reason, note, quantity FROM stock_writeoffs WHERE product_id = ? ORDER BY id DESC LIMIT 1", (Object) p.getId());
    }

    private String journal(Product p) {
        return jdbc.queryForObject("SELECT details FROM admin_audit_log WHERE action = 'STOCK_FIX' AND entity_id = ? ORDER BY id DESC LIMIT 1", String.class, id(p));
    }

    private void received(Product p, int units, String unit) {
        SupplyView v = expected(new Bought(id(p), units, unit));
        long box = open(v);
        count(v, box, id(p), units, null, 0);
        agree(v, box, id(p), Way.KEEP, null);
        post(v, box, true);
    }

    @Test
    void aFoundUnitCostsWhatTheLastKnownOneDid() {
        Product mouse = shown(190_000);
        received(mouse, 2, "700.00");
        as(OTHER);
        assertThat(fix(mouse, ShelfFix.FOUND, 1, 2)).isEqualTo(new ShelfFixed(3, 0));
        assertThat(lastLot(mouse)).containsEntry("kind", "MANUAL").containsEntry("qty_in", 1).containsEntry("cost", 70_000L).containsEntry("guessed", true);
        assertThat(lotsLeftOf(mouse)).isEqualTo(3);
        assertThat(journal(mouse)).contains("нашли на полке", "2 → 3").doesNotContain("700");
        assertThat(costs.product(id(mouse)).lots()).anySatisfy(l -> {
            assertThat(l.kind()).isEqualTo("MANUAL");
            assertThat(l.preliminary()).isTrue();
        });
    }

    @Test
    void aFoundUnitOfUnknownCostStaysUnknown() {
        Product mouse = shown(190_000, 1);
        fix(mouse, ShelfFix.FOUND, 2, 1);
        assertThat(lastLot(mouse)).containsEntry("qty_in", 2).containsEntry("cost", null).containsEntry("guessed", false);
    }

    @Test
    void aTakenOverCostIsNotTakenOverAgain() {
        Product mouse = shown(190_000, 1);
        jdbc.update("UPDATE stock_lots SET unit_cost_minor = 50000, cost_guessed = 1 WHERE product_id = ?", (Object) mouse.getId());
        fix(mouse, ShelfFix.FOUND, 1, 1);
        assertThat(lastLot(mouse)).containsEntry("cost", null);
    }

    @Test
    void foundUnitsGoToThePeopleWaiting() {
        Product mouse = shown(190_000);
        long user = waiting(mouse);
        assertThat(fix(mouse, ShelfFix.FOUND, 2, 0)).isEqualTo(new ShelfFixed(2, 1));
        assertThat(placeOf(user)).isEqualTo("HELD:1");
    }

    @Test
    void goneUnitsLeaveTheOldestLotAndAreWrittenOff() {
        Product mouse = shown(190_000, 2, 3);
        assertThat(fix(mouse, ShelfFix.MISSING, 3, 5).stock()).isEqualTo(2);
        assertThat(lotQtyLeft(mouse)).containsExactly(0, 2);
        assertThat(writeoff(mouse)).containsEntry("reason", "INVENTORY").containsEntry("quantity", 3);
        fix(mouse, ShelfFix.TAKEN, 1, 2);
        assertThat(writeoff(mouse)).containsEntry("reason", "OTHER").containsEntry("note", "Забрали себе");
    }

    @Test
    void unitsKeptForCustomersAreNotTaken() {
        Product mouse = shown(190_000);
        long user = waiting(mouse);
        fix(mouse, ShelfFix.FOUND, 2, 0);
        refused(InventoryError.UNITS_HELD, () -> fix(mouse, ShelfFix.BROKEN, 2, 2));
        assertThat(placeOf(user)).isEqualTo("HELD:1");
        assertThat(stockOf(mouse)).isEqualTo(2);
        fix(mouse, ShelfFix.BROKEN, 1, 2);
        assertThat(placeOf(user)).isEqualTo("HELD:1");
        refused(InventoryError.OUT_OF_STOCK, () -> fix(mouse, ShelfFix.BROKEN, 5, 1));
    }

    @Test
    void whatWasSeenBeforeIsNotPutRight() {
        Product mouse = shown(190_000, 2);
        fix(mouse, ShelfFix.FOUND, 1, 2);
        refused(CatalogError.STOCK_CONFLICT, () -> fix(mouse, ShelfFix.FOUND, 1, 2));
        assertThat(stockOf(mouse)).isEqualTo(3);
        refused(InventoryError.STOCK_REASON_REQUIRED, () -> fix(mouse, null, 1, 3));
        refused(InventoryError.STOCK_REASON_REQUIRED_OTHER, () -> fix(mouse, ShelfFix.OTHER, 1, 3));
        refused(InventoryError.BAD_UNITS, () -> fix(mouse, ShelfFix.FOUND, 0, 3));
    }

    @Test
    void aVariantIsPutRightByItself() {
        Product p = withVariants("Чёрный", "Белый");
        UUID black = UUID.fromString(variant(p, "Чёрный"));
        refused(ProcurementError.VARIANT_REQUIRED, () -> fix(p, ShelfFix.FOUND, 1, 0));
        refused(ProcurementError.BAD_VARIANT, () -> shelf.fix(UUID.fromString(id(p)), new ShelfFixRequest(key(), ShelfFix.FOUND, 1, null, 0)));
        shelf.fix(UUID.fromString(id(p)), new ShelfFixRequest(black, ShelfFix.FOUND, 2, null, 0));
        assertThat(jdbc.queryForObject("SELECT stock FROM product_variants WHERE id = UUID_TO_BIN(?)", Integer.class, black.toString())).isEqualTo(2);
        assertThat(stockOf(p)).isEqualTo(2);
        assertThat(lotsLeftOf(p)).isEqualTo(2);
        assertThat(journal(p)).contains("Чёрный");
    }
}
