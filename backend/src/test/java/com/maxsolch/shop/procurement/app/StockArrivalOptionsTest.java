package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProductQueues;
import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.inventory.app.LotLedger;
import com.maxsolch.shop.inventory.domain.StockLot;
import com.maxsolch.shop.platform.security.AdminAccess;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.CostingDtos.BatchLineOptionDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** «Приход на склад»: the dialog's options; money (last cost, batch cost) only for admins with «Финансы». */
class StockArrivalOptionsTest {

    Products products = mock(Products.class);
    LotLedger ledger = mock(LotLedger.class);
    LotSources sources = mock(LotSources.class);
    ProductQueues queues = mock(ProductQueues.class);
    AdminAccess access = mock(AdminAccess.class);
    CurrentActor actor = mock(CurrentActor.class);
    StockArrivalOptions options = new StockArrivalOptions(products, ledger, sources, queues, access, actor);
    Product product = new Product();
    String id;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(product, "id", UuidUtil.randomBytes());
        id = UuidUtil.toString(product.getId());
        when(products.findById(any())).thenReturn(Optional.of(product));
        when(actor.userId()).thenReturn(7L);
        StockLot priced = new StockLot();
        priced.setKind("MANUAL");
        priced.setUnitCostMinor(45_000L);
        priced.setUnitExtraMinor(5_000L);
        ReflectionTestUtils.setField(priced, "id", 3L);
        when(ledger.lotsOfProduct(product.getId())).thenReturn(List.of(priced));
        when(sources.batchLines(any(), any())).thenReturn(List.of(
                new BatchLineOptionDto(11L, 5L, "Поставка №5", null, null, 10, 10, 38_000L, false, null)));
        when(queues.waitingByProduct()).thenReturn(Map.of(id, new int[]{2, 3}));
    }

    @Test
    void withFinanceTheDialogPrefillsTheLastCostOfTheLine() {
        when(access.canSeeFinance(7L)).thenReturn(true);

        StockArrivalOptions.StockArrivalOptionsDto dto = options.of(id);

        assertThat(dto.showCost()).isTrue();
        assertThat(dto.lastCosts()).singleElement().satisfies(c -> {
            assertThat(c.purchaseMinor()).isEqualTo(40_000L);
            assertThat(c.extraMinor()).isEqualTo(5_000L);
        });
        assertThat(dto.batchLines().get(0).costUnitMinor()).isEqualTo(38_000L);
        assertThat(dto.waitingPeople()).isEqualTo(2);
        assertThat(dto.waitingUnits()).isEqualTo(3);
    }

    @Test
    void withoutFinanceNoMoneyLeavesTheServer() {
        when(access.canSeeFinance(7L)).thenReturn(false);

        StockArrivalOptions.StockArrivalOptionsDto dto = options.of(id);

        assertThat(dto.showCost()).isFalse();
        assertThat(dto.lastCosts()).isEmpty();
        assertThat(dto.batchLines()).singleElement().satisfies(l -> {
            assertThat(l.batchTitle()).isEqualTo("Поставка №5");
            assertThat(l.costUnitMinor()).isNull();
        });
    }
}
