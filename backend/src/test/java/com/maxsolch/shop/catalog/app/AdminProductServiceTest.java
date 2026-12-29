package com.maxsolch.shop.catalog.app;

import org.springframework.test.util.ReflectionTestUtils;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import org.mockito.ArgumentCaptor;
import com.maxsolch.shop.media.app.ImageStorageService;
import com.maxsolch.shop.catalog.infra.ProductRepository;
import com.maxsolch.shop.catalog.domain.CatalogSnapshot;
import com.maxsolch.shop.translation.app.TranslationService;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.catalog.app.ProductUpsertRequest.VariantInput;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * A5 / K-2: saving the product form never touches the stock. A page opened before the stock left the form may still
 * send one: the same number passes, another is refused.
 */
@ExtendWith(MockitoExtension.class)
class AdminProductServiceTest {

    @Mock ProductRepository productRepository;
    @Mock CatalogDirectory catalogDirectory;
    @Mock BrandAdminService brandService;
    @Mock ImageStorageService imageStorageService;
    @Mock SlugService slugService;
    @Mock TranslationService translationService;
    @Mock ProductStock stock;

    com.maxsolch.shop.preorder.infra.PreorderSubscriptionRepository preorderSubs =
            org.mockito.Mockito.mock(com.maxsolch.shop.preorder.infra.PreorderSubscriptionRepository.class);
    /** The lines somebody waits for: ids of variants, null — the product itself. */
    final List<byte[]> waited = new java.util.ArrayList<>();
    AdminProductService service;
    Product product;
    String id;

    @BeforeEach
    void setUp() {
        com.maxsolch.shop.preorder.app.WaitingCounts waitingCounts = new com.maxsolch.shop.preorder.app.WaitingCounts(preorderSubs);
        ProductQueues queues = new ProductQueues() {
            public void closeFor(byte[] productId) {
            }

            public boolean wanted(byte[] productId, byte[] variantId) {
                return waited.stream().anyMatch(v -> java.util.Arrays.equals(v, variantId));
            }

            public java.util.Map<String, int[]> waitingByProduct() {
                return waitingCounts.byProduct();
            }
        };
        service = new AdminProductService(productRepository, new ProductStorefront(slugService, productRepository),
                translationService, catalogDirectory, brandService,
                stock,
                queues, org.mockito.Mockito.mock(com.maxsolch.shop.platform.tx.DomainEvents.class),
                java.time.Clock.systemUTC());
        lenient().when(catalogDirectory.load()).thenReturn(CatalogSnapshot.EMPTY);
        lenient().when(catalogDirectory.snapshot()).thenReturn(CatalogSnapshot.EMPTY);
        product = new Product();
        ReflectionTestUtils.setField(product, "id", UuidUtil.randomBytes());
        product.retitle("Mouse X");
        product.changeSlug("mouse-x");
        product.reprice(90_000);
        product.changeStock(1); // two units sold while the form was open (it showed 3)
        id = UuidUtil.toString(product.getId());
        lenient().when(productRepository.findByIdForUpdate(any())).thenReturn(Optional.of(product));
        lenient().when(productRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void sortByDemandPutsTheMostWantedFirstAndKeepsTheRestInOrder() {
        Product a = named("A");
        Product b = named("B");
        Product c = named("C");
        Product d = named("D");
        when(productRepository.findAllNotArchived()).thenReturn(List.of(a, b, c, d));
        when(preorderSubs.waitingByProduct()).thenReturn(List.of(
                new Object[]{c.getId(), 5L, 6L}, new Object[]{b.getId(), 2L, 9L}));

        List<AdminProductDto> plain = service.list(null);
        List<AdminProductDto> byDemand = service.list("demand");

        assertThat(plain).extracting(AdminProductDto::title).containsExactly("A", "B", "C", "D");
        assertThat(byDemand).extracting(AdminProductDto::title).containsExactly("C", "B", "A", "D");
        assertThat(byDemand.get(0).waitingPeople()).isEqualTo(5);
        assertThat(byDemand.get(0).waitingQty()).isEqualTo(6);
        assertThat(byDemand.get(3).waitingPeople()).isZero();
    }

    private static Product named(String title) {
        Product p = new Product();
        ReflectionTestUtils.setField(p, "id", UuidUtil.randomBytes());
        p.retitle(title);
        p.changeSlug(title.toLowerCase());
        p.reprice(100);
        return p;
    }

    private static ProductUpsertRequest req(Integer stock, List<VariantInput> variants) {
        return new ProductUpsertRequest("Mouse X", "new description", 90_000, null, stock, null,
                null, variants, null, null, null, null, null,
                null, null, null, null, null, null, null);
    }

    private static ProductUpsertRequest seoReq(String brand, String sku) {
        return new ProductUpsertRequest("Mouse X", "new description", 90_000, null, null, null,
                null, null, null, null, null, null, sku,
                null, null, brand, null, null, null, null);
    }

    @Test
    void skuIsSavedTrimmedAndBlankClears() {
        when(productRepository.skuTaken("MX-01", product.getId())).thenReturn(false);
        AdminProductDto saved = service.update(id, seoReq(null, " MX-01 "));
        assertThat(saved.sku()).isEqualTo("MX-01");

        saved = service.update(id, seoReq(null, ""));
        assertThat(saved.sku()).isNull();
    }

    @Test
    void nullSkuKeepsTheStoredValue() {
        product.changeSku("V-1");
        AdminProductDto saved = service.update(id, seoReq(null, null));
        assertThat(saved.sku()).isEqualTo("V-1");
    }

    @Test
    void skuOfAnotherProductIsRejected() {
        when(productRepository.skuTaken("MX-01", product.getId())).thenReturn(true);
        assertThatThrownBy(() -> service.update(id, seoReq(null, "MX-01")))
                .isInstanceOf(DomainException.BadRequest.class)
                .hasMessageContaining("MX-01");
        verify(productRepository, never()).save(any());
    }

    @Test
    void untouchedStockIsKept() {
        AdminProductDto saved = service.update(id, req(null, null));

        assertThat(saved.stock()).isEqualTo(1);
        assertThat(saved.description()).isEqualTo("new description");
    }

    @Test
    void theSameStockPassesAndAnotherOneIsRefused() {
        assertThat(service.update(id, req(1, null)).stock()).isEqualTo(1);

        assertThatThrownBy(() -> service.update(id, req(3, null)))
                .isInstanceOf(DomainException.Conflict.class)
                .hasMessageContaining("Mouse X")
                .extracting("code").isEqualTo("STOCK_NOT_EDITED_HERE");
        assertThat(product.getStock()).isEqualTo(1);
    }

    @Test
    void variantsAreRenamedAndAddedWithoutTouchingTheirStock() {
        ProductVariant white = added("white", 2);

        AdminProductDto saved = service.update(id, req(null, List.of(
                new VariantInput(UuidUtil.toString(white.getId()), "snow", null), new VariantInput(null, "red", 0))));

        assertThat(saved.variants()).extracting(v -> v.name() + ":" + v.stock()).containsExactly("snow:2", "red:0");
        assertThat(saved.stock()).isEqualTo(2); // rollup
        verifyNoInteractions(stock);
    }

    @Test
    void anotherStockOfAVariantIsRefusedANewOneIncluded() {
        ProductVariant white = added("white", 1);

        for (VariantInput v : List.of(new VariantInput(UuidUtil.toString(white.getId()), "white", 4), new VariantInput(null, "red", 2))) {
            assertThatThrownBy(() -> service.update(id, req(null, List.of(v))))
                    .isInstanceOf(DomainException.Conflict.class)
                    .hasMessageContaining("Mouse X / " + v.name())
                    .extracting("code").isEqualTo("STOCK_NOT_EDITED_HERE");
        }
    }

    @Test
    void theFirstVariantTakesTheUnitsOfTheProduct() {
        service.update(id, req(null, List.of(new VariantInput(null, "white", null), new VariantInput(null, "black", null))));

        ArgumentCaptor<ProductVariant> heir = ArgumentCaptor.forClass(ProductVariant.class);
        verify(stock).giveToVariant(any(), heir.capture(), org.mockito.ArgumentMatchers.eq(1));
        assertThat(heir.getValue().getName()).isEqualTo("white");
    }

    @Test
    void theFirstVariantIsRefusedWhilePeopleWaitForTheProductItself() {
        waited.add(null);

        assertThatThrownBy(() -> service.update(id, req(null, List.of(new VariantInput(null, "white", null)))))
                .isInstanceOf(DomainException.Conflict.class).hasMessageContaining("ждут покупатели");
        verify(productRepository, never()).save(any());
    }

    @Test
    void onlyAnEmptyVariantNobodyWaitsForIsRemoved() {
        ProductVariant white = added("white", 2);
        ProductVariant black = added("black", 3);
        ProductUpsertRequest withoutBlack = req(null, List.of(new VariantInput(UuidUtil.toString(white.getId()), "white", null)));

        assertThatThrownBy(() -> service.update(id, withoutBlack))
                .isInstanceOf(DomainException.Conflict.class).hasMessageContaining("на полке 3 шт");
        black.changeStock(0);
        waited.add(black.getId());
        assertThatThrownBy(() -> service.update(id, withoutBlack))
                .isInstanceOf(DomainException.Conflict.class).hasMessageContaining("ждут покупатели");
        waited.clear();

        AdminProductDto saved = service.update(id, withoutBlack);

        assertThat(saved.variants()).hasSize(1);
        assertThat(saved.stock()).isEqualTo(2);
    }

    private ProductVariant added(String name, int units) {
        ProductVariant v = variant(name, units);
        product.getVariants().add(v);
        product.syncStockFromVariants();
        return v;
    }

    private ProductVariant variant(String name, int stock) {
        ProductVariant v = new ProductVariant();
        v.assignId(UuidUtil.randomBytes());
        v.attachTo(product);
        v.rename(name);
        v.changeStock(stock);
        return v;
    }
}
