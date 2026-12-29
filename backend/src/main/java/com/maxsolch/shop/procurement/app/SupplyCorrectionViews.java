package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCorrectedSale;

import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyPriceChoice;
import com.maxsolch.shop.procurement.app.SupplyBoxViews.SupplyReceiptPrice;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** «Исправить» goods that were ordered or have come already: what is wrong, and what putting it right changes. */
public final class SupplyCorrectionViews {

    static final String BELOW_PURCHASE = "PRICE_BELOW_PURCHASE";

    /** PRICE — «Не та закупка», RATE — «Не тот курс», QTY — «Не то количество», GOODS — «Не тот товар». */
    public enum SupplyCorrectionKind {
        PRICE, RATE, QTY, GOODS;

        /** Only what we pay is wrong; what is in the shop stays as it is. */
        boolean money() {
            return this == PRICE || this == RATE;
        }
    }

    /**
     * @param lineId     of all but RATE
     * @param documentId of RATE: the order that was paid in another currency
     * @param unitMinor  PRICE: what one unit was bought for, in {@code currency} — the one the goods of the supply are kept in
     * @param rate       RATE: UAH for one unit of the currency of the order
     * @param units      QTY: how many of the line have really come, broken ones too; GOODS: how many are other goods, null — all
     * @param goods      GOODS: which of the line are wrong; null — those of the line itself
     * @param instead    GOODS: what they really are
     * @param sales      GOODS: what the customers have really got, when more units are wrong than lie on the shelf
     * @param reason     always asked for when it is written down
     * @param price      QTY, when more has come: what the units are sold for, by the price of the preview
     */
    public record SupplyCorrection(SupplyCorrectionKind kind, String lineId, String documentId, Long unitMinor, String currency, String rate, Integer units, String goods,
                                   String instead, List<SupplySoldGoods> sales, String reason, SupplyPriceChoice price) {
    }

    /** @param corrected true — the customer has got the goods they really were, false — another unit of the goods in the order */
    public record SupplySoldGoods(UUID orderId, boolean corrected) {
    }

    /**
     * Sums in UAH kopecks; without «Финансы» there are none.
     *
     * @param token    null — it changes nothing
     * @param was      and {@code became} — by the kind: a unit in its currency, a rate, units, goods
     * @param rows     only what is different
     * @param reserved units taken by orders that are not sales yet
     * @param sales    the orders whose profit changes; the orders themselves do not
     * @param price    units get on the shelf: the price has to be agreed to; null — nothing to ask
     */
    public record SupplyCorrectionPreview(String token, Instant expires, String was, String became, List<SupplyCorrectedRow> rows, int sold, int reserved,
                                          Long profitBeforeMinor, Long profitAfterMinor, List<SupplyCorrectedSale> sales, List<String> warnings,
                                          SupplyReceiptPrice price) {
        SupplyCorrectionPreview signed(String token) {
            return new SupplyCorrectionPreview(token, expires, was, became, rows, sold, reserved, profitBeforeMinor, profitAfterMinor, sales, warnings, price);
        }

        SupplyCorrectionPreview withoutMoney() {
            return new SupplyCorrectionPreview(token, expires, was, became, rows.stream().filter(r -> r.cameBefore() != r.cameAfter())
                    .map(r -> new SupplyCorrectedRow(r.lineId(), r.goods(), r.title(), r.variant(), r.picture(), r.cameBefore(), r.cameAfter(), null, null, null, null))
                    .toList(), sold, reserved, null, null, List.of(), withoutPurchase(warnings), price);
        }
    }

    /**
     * @param cameBefore     units that have come
     * @param purchaseBefore of the whole line; null — not known
     * @param unitBefore     what one costs with the expenses
     */
    public record SupplyCorrectedRow(String lineId, String goods, String title, String variant, String picture, int cameBefore, int cameAfter, Long purchaseBefore,
                                     Long purchaseAfter, Long unitBefore, Long unitAfter) {
    }

    /** Whoever sees that a price is below the purchase finds the purchase by trying prices. */
    static List<String> withoutPurchase(List<String> warnings) {
        return warnings.stream().filter(w -> !BELOW_PURCHASE.equals(w)).toList();
    }

    private SupplyCorrectionViews() {
    }
}
