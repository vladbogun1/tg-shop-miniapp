package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.BatchCost.Allocation;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyCostGap;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The money of a supply: what was paid, how it lies on the goods, and what a change of it would do. Only for «Финансы». Sums in UAH kopecks. */
public final class SupplyCostViews {

    public enum SupplyCostAction { ADD, CHANGE, REMOVE, CLOSE, OPEN }

    /**
     * @param expenseId of CHANGE and REMOVE
     * @param again     the same sum was really paid twice
     * @param belowZero goods may cost less than nothing after it
     * @param reason    of any change to costs that were closed, and of opening them
     */
    public record SupplyCostCommand(SupplyCostAction action, String expenseId, SupplyCostTerms terms, boolean again, boolean belowZero, String reason) {
    }

    /**
     * @param amountMinor of its own currency; below zero — a compensation
     * @param rate        UAH for one unit; null — UAH, or not known yet
     * @param method      null — by the rule: a transport by weight when everything is weighed, the rest by value
     * @param lineIds     only these goods; empty — all of them
     * @param parts       by line; MANUAL — the share in the currency of the expense, without a sign; BY_WEIGHT — grams of one unit
     * @param compensates the expense it gives back
     */
    public record SupplyCostTerms(BatchExpense.Kind kind, Long amountMinor, String currency, String rate, LocalDate spentOn, String note,
                                  Allocation method, List<String> lineIds, Map<String, Long> parts, String compensates) {
    }

    /**
     * @param token  null — cannot be done like this: {@code gaps}, {@code duplicate} or {@code belowZero} say why
     * @param method how the expense is really divided
     */
    public record SupplyCostPreview(String token, Instant expires, Set<SupplyCostGap> gaps, boolean duplicate, boolean belowZero, Allocation method,
                                    long totalBeforeMinor, long totalAfterMinor, long leftMinor, List<SupplyCostRow> rows, SupplyCostImpact impact) {
    }

    /**
     * @param goods         a line has several rows when other goods came by it
     * @param purchaseMinor null — not known
     * @param shareMinor    of the expense in question
     */
    public record SupplyCostRow(String lineId, String goods, String title, String variant, String picture, int units, int came, Integer weightG, Long purchaseMinor,
                                long extraBeforeMinor, long extraAfterMinor, long shareMinor, Long unitBeforeMinor, Long unitAfterMinor) {
    }

    /** @param profitBeforeMinor of the units already sold; null — not known */
    public record SupplyCostImpact(int units, int sold, int reserved, Long profitBeforeMinor, Long profitAfterMinor) {
    }

    /**
     * @param currency      the goods are kept in it: hryvnias, unless they were received on the old screen
     * @param gaps          why the costs cannot be closed
     * @param lostMinor     of it — damaged goods
     * @param unreturnedMinor paid besides the purchase for goods that will not come
     * @param leftMinor     lies on nothing
     * @param roundingMinor what whole kopecks of a unit do not show
     */
    public record SupplyCostView(long revision, String currency, Supply.Freight freight, LocalDate freightDue, boolean closed, Set<SupplyCostGap> gaps,
                                 long purchaseMinor, long expensesMinor, long lostMinor, long unreturnedMinor, long leftMinor, long roundingMinor, List<SupplyCostExpense> expenses,
                                 List<SupplyCostRow> rows) {
    }

    /**
     * @param uahMinor null — the rate is not known
     * @param method   chosen, {@code used} — how it is really divided
     * @param charge   it is printed on the order {@code documentId}: only its division may be changed
     */
    public record SupplyCostExpense(String id, BatchExpense.Kind kind, long amountMinor, String currency, String rate, Long uahMinor, LocalDate spentOn,
                                    String note, String by, Instant at, Allocation method, Allocation used, List<String> lineIds, Map<String, Long> parts,
                                    String compensates, String documentId, boolean charge, List<SupplyCostFile> files) {
    }

    public record SupplyCostFile(String id, String name, String contentType, long size) {
    }

    private SupplyCostViews() {
    }
}
