package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCorrectedSale;

import java.time.Instant;
import java.util.List;

/** «Исправить» goods that were ordered or have come already: what is wrong, and what putting it right changes. */
public final class SupplyCorrectionViews {

    /** PRICE — «Не та закупка», RATE — «Не тот курс». */
    public enum SupplyCorrectionKind { PRICE, RATE }

    /**
     * @param lineId     of PRICE
     * @param documentId of RATE: the order that was paid in another currency
     * @param unitMinor  PRICE: what one unit was bought for, in {@code currency} — the one the goods of the supply are kept in
     * @param rate       RATE: UAH for one unit of the currency of the order
     * @param reason     always asked for when it is written down
     */
    public record SupplyCorrection(SupplyCorrectionKind kind, String lineId, String documentId, Long unitMinor, String currency, String rate, String reason) {
    }

    /**
     * Sums in UAH kopecks.
     *
     * @param token    null — it changes nothing
     * @param was      and {@code became} — by the kind: a unit in its currency, a rate
     * @param rows     only what is different
     * @param reserved units taken by orders that are not sales yet
     * @param sales    the orders whose profit changes; the orders themselves do not
     */
    public record SupplyCorrectionPreview(String token, Instant expires, String was, String became, List<SupplyCorrectedRow> rows, int sold, int reserved,
                                          Long profitBeforeMinor, Long profitAfterMinor, List<SupplyCorrectedSale> sales, List<String> warnings) {
    }

    /**
     * @param cameBefore     units that have come
     * @param purchaseBefore of the whole line; null — not known
     * @param unitBefore     what one costs with the expenses
     */
    public record SupplyCorrectedRow(String lineId, String title, String variant, String picture, int cameBefore, int cameAfter, Long purchaseBefore,
                                     Long purchaseAfter, Long unitBefore, Long unitAfter) {
    }

    private SupplyCorrectionViews() {
    }
}
