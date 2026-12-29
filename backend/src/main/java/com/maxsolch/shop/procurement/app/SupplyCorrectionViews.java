package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCorrectedSale;

import java.time.Instant;
import java.util.List;

/** «Исправить» goods that were ordered or have come already: what is wrong, and what putting it right changes. */
public final class SupplyCorrectionViews {

    /** PRICE — «Не та закупка», RATE — «Не тот курс», QTY — «Не то количество». */
    public enum SupplyCorrectionKind {
        PRICE, RATE, QTY;

        /** Only what we pay is wrong; what is in the shop stays as it is. */
        boolean money() {
            return this != QTY;
        }
    }

    /**
     * @param lineId     of PRICE and QTY
     * @param documentId of RATE: the order that was paid in another currency
     * @param unitMinor  PRICE: what one unit was bought for, in {@code currency} — the one the goods of the supply are kept in
     * @param rate       RATE: UAH for one unit of the currency of the order
     * @param units      QTY: how many of the line have really come, broken ones too
     * @param reason     always asked for when it is written down
     */
    public record SupplyCorrection(SupplyCorrectionKind kind, String lineId, String documentId, Long unitMinor, String currency, String rate, Integer units,
                                   String reason) {
    }

    /**
     * Sums in UAH kopecks; without «Финансы» there are none.
     *
     * @param token    null — it changes nothing
     * @param was      and {@code became} — by the kind: a unit in its currency, a rate, units
     * @param rows     only what is different
     * @param reserved units taken by orders that are not sales yet
     * @param sales    the orders whose profit changes; the orders themselves do not
     */
    public record SupplyCorrectionPreview(String token, Instant expires, String was, String became, List<SupplyCorrectedRow> rows, int sold, int reserved,
                                          Long profitBeforeMinor, Long profitAfterMinor, List<SupplyCorrectedSale> sales, List<String> warnings) {
        SupplyCorrectionPreview signed(String token) {
            return new SupplyCorrectionPreview(token, expires, was, became, rows, sold, reserved, profitBeforeMinor, profitAfterMinor, sales, warnings);
        }

        SupplyCorrectionPreview withoutMoney() {
            return new SupplyCorrectionPreview(token, expires, was, became, rows.stream().filter(r -> r.cameBefore() != r.cameAfter())
                    .map(r -> new SupplyCorrectedRow(r.lineId(), r.title(), r.variant(), r.picture(), r.cameBefore(), r.cameAfter(), null, null, null, null))
                    .toList(), sold, reserved, null, null, List.of(), warnings);
        }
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
