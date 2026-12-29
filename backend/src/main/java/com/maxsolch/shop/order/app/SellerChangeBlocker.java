package com.maxsolch.shop.order.app;

import com.maxsolch.shop.order.domain.Order;
import org.springframework.lang.Nullable;

/** Why an order must stay with its legal seller: from each module that already did something in the seller's name. */
public interface SellerChangeBlocker {

    /** Asked under the order's row lock. The reason for the admin («есть ТТН …»); null = nothing holds it. */
    @Nullable
    String blocked(Order order, String toSellerId);
}
