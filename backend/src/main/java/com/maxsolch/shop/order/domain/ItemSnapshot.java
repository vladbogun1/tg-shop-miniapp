package com.maxsolch.shop.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Arrays;
import java.util.Objects;

/** An order line as it was at one moment. All null but the id = a removal from before the journal existed. */
@Getter
@Embeddable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ItemSnapshot {

    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "product_id", columnDefinition = "BINARY(16)")
    private byte[] productId;

    @Column(name = "variant_id", columnDefinition = "BINARY(16)")
    private byte[] variantId;

    @Column(name = "title", length = 255)
    private String title;

    @Column(name = "variant_name", length = 128)
    private String variantName;

    @Column(name = "price_minor")
    private Long priceMinor;

    @Column(name = "gift")
    private Boolean gift;

    @Column(name = "quantity")
    private Integer quantity;

    public static ItemSnapshot of(OrderItem i) {
        return of(i, i.getQuantity());
    }

    /** The line with another quantity: only the units the change is about. */
    public static ItemSnapshot of(OrderItem i, int quantity) {
        return new ItemSnapshot(i.getId(), i.getProductId(), i.getVariantId(), i.getTitleSnapshot(),
                i.getVariantNameSnapshot(), i.getPriceMinorSnapshot(), i.isGift(), quantity);
    }

    ItemSnapshot withQuantity(int units) {
        return new ItemSnapshot(itemId, productId, variantId, title, variantName, priceMinor, gift, units);
    }

    /** The same goods at the same price in the same number: putting them back undoes the change. */
    boolean sameGoods(ItemSnapshot o) {
        return o != null && productId != null && Arrays.equals(productId, o.productId)
                && Arrays.equals(variantId, o.variantId) && Objects.equals(gift, o.gift)
                && Objects.equals(quantity, o.quantity) && Objects.equals(priceMinor, o.priceMinor);
    }

    /** «Название (вариант) ×2», for the admin journal. */
    public String label() {
        return title + (variantName == null || variantName.isBlank() ? "" : " (" + variantName + ")")
                + (quantity != null && quantity > 1 ? " ×" + quantity : "");
    }
}
