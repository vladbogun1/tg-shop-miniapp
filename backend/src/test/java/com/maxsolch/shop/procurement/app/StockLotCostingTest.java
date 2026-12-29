package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.inventory.app.LotLedger;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.app.CostingDtos.ReconcileDto;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** «Выровнять» lots with the stock — margin and «Финансы» rest on them. */
class StockLotCostingTest {

    private final LotLedger ledger = mock(LotLedger.class);
    private final Products products = mock(Products.class);
    private final StockLotCosting costing = new StockLotCosting(mock(CostingService.class), products, ledger);

    private static Product product(String title, int stock) {
        Product p = new Product();
        OrderFixtures.set(p, "id", UuidUtil.randomBytes());
        p.retitle(title);
        p.changeStock(stock);
        return p;
    }

    private static StockLot lot(Product p, StockLot.Kind kind, int left, Long cost) {
        StockLot l = new StockLot();
        l.setProductId(p.getId());
        l.setKind(kind.name());
        l.setQtyIn(left);
        l.setQtyLeft(left);
        l.setUnitCostMinor(cost);
        return l;
    }

    @Test
    void reconcile_resyncsOnlyProductsWhoseLotsDriftedFromTheStock() {
        Product drifted = product("Дрейф", 10);
        Product fine = product("Норма", 5);
        when(products.findAll()).thenReturn(List.of(drifted, fine));
        when(ledger.allLots()).thenReturn(List.of(
                lot(drifted, StockLot.Kind.OPENING, 7, null),   // lots 7, shelf 10
                lot(fine, StockLot.Kind.OPENING, 5, null)));

        ReconcileDto r = costing.reconcile();

        assertThat(r.keys()).isEqualTo(2);
        assertThat(r.fixed()).isEqualTo(1);
        assertThat(r.details()).singleElement().asString().contains("Дрейф").contains("7").contains("10");
        verify(ledger).syncProduct(drifted);
        verify(ledger, never()).syncProduct(fine);
    }

    @Test
    void reconcile_aProductWithNoLotsButStockIsFixed() {
        Product p = product("Без партий", 3);
        when(products.findAll()).thenReturn(List.of(p));
        when(ledger.allLots()).thenReturn(List.of());

        assertThat(costing.reconcile().fixed()).isEqualTo(1);
        verify(ledger).syncProduct(p);
    }
}
