package com.maxsolch.shop.catalog.app;

import com.maxsolch.shop.catalog.domain.CatalogSnapshot;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.infra.ProductRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The list's quick edit changes the price: a stale one is a conflict, a stock is refused. */
@ExtendWith(MockitoExtension.class)
class ProductQuickEditTest {

    @Mock ProductRepository productRepository;
    @Mock CatalogDirectory catalogDirectory;

    ProductQuickEdit quick;
    Product product;
    String id;

    @BeforeEach
    void setUp() {
        quick = new ProductQuickEdit(productRepository, catalogDirectory);
        lenient().when(catalogDirectory.load()).thenReturn(CatalogSnapshot.EMPTY);
        product = new Product();
        ReflectionTestUtils.setField(product, "id", UuidUtil.randomBytes());
        product.retitle("Mouse X");
        product.changeSlug("mouse-x");
        product.reprice(90_000);
        product.changeStock(5);
        id = UuidUtil.toString(product.getId());
        lenient().when(productRepository.findByIdForUpdate(any())).thenReturn(Optional.of(product));
        lenient().when(productRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void priceChangesAndStockStaysUntouched() {
        AdminProductDto saved = quick.apply(id, new ProductQuickEditRequest(80_000L, 90_000L, null));

        assertThat(saved.priceMinor()).isEqualTo(80_000);
        assertThat(saved.stock()).isEqualTo(5);
    }

    @Test
    void anEditWithNothingToChangeIsRefused() {
        assertThatThrownBy(() -> quick.apply(id, new ProductQuickEditRequest(null, null, null)))
                .isInstanceOf(DomainException.BadRequest.class)
                .extracting("code").isEqualTo("QUICK_EDIT_EMPTY");
        verify(productRepository, never()).save(any());
    }

    @Test
    void unknownProductIsNotFound() {
        when(productRepository.findByIdForUpdate(any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> quick.apply(id, new ProductQuickEditRequest(1L, null, null))).isInstanceOf(DomainException.NotFound.class);
    }

    @Test
    void stalePriceIsAConflictAndNothingIsSaved() {
        product.reprice(95_000); // somebody changed it in the editor
        assertThatThrownBy(() -> quick.apply(id, new ProductQuickEditRequest(80_000L, 90_000L, null)))
                .isInstanceOf(DomainException.Conflict.class)
                .hasMessageContaining("было 90000, стало 95000")
                .extracting("code").isEqualTo("PRICE_CONFLICT");
        assertThat(product.getPriceMinor()).isEqualTo(95_000);
        verify(productRepository, never()).save(any());
    }

    @Test
    void aStockFromAnOldPageIsRefused() {
        assertThatThrownBy(() -> quick.apply(id, new ProductQuickEditRequest(null, null, 8)))
                .isInstanceOf(DomainException.Conflict.class)
                .extracting("code").isEqualTo("STOCK_NOT_EDITED_HERE");
        assertThat(product.getStock()).isEqualTo(5);
        verify(productRepository, never()).save(any());
    }
}
