package com.maxsolch.shop.seller.app;

import com.maxsolch.shop.seller.domain.SellerRule;
import org.springframework.lang.Nullable;

/** What a seller needs to take new orders, from each module that works in its name. */
public interface SellerReadiness {

    /** Why it cannot take new orders under this rule, for the admin («нет ключа Новой почты»); null = it can. */
    @Nullable
    String notReady(String sellerId, SellerRule rule);
}
