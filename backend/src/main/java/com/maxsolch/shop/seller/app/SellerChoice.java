package com.maxsolch.shop.seller.app;

import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.seller.domain.SellerPick;
import com.maxsolch.shop.seller.domain.SellerRule;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * The seller of a new order. Chosen once, at the checkout: the payment page, the receipt and the waybill all follow
 * it. Two checkouts at the same moment may both see the same turnover; {@code reserve} covers that.
 */
@Slf4j
@Service
public class SellerChoice {

    private final Sellers sellers;
    private final SellerPlan plan;

    SellerChoice(Sellers sellers, SellerPlan plan) {
        this.sellers = sellers;
        this.plan = plan;
    }

    /** Never fails an order: when the split cannot choose, the main seller takes it. */
    public byte[] forNewOrder(long totalMinor) {
        if (plan.rule() == SellerRule.TURNOVER) {
            try {
                Optional<String> picked = SellerPick.of(plan.candidates(), totalMinor);
                if (picked.isPresent()) {
                    return UuidUtil.toBytes(picked.get());
                }
                log.warn("No seller has room for an order of {}: it goes to the main one", totalMinor);
            } catch (RuntimeException e) {
                log.warn("The seller split failed, the order goes to the main seller", e);
            }
        }
        return UuidUtil.toBytes(sellers.main().id());
    }
}
