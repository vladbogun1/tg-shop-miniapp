package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.TypedLine;

import java.util.List;

/**
 * What one command of a person changed ({@code supply_events.after_data}): enough to show it in the history and to take it back.
 *
 * @param said  words of a person about a field: before and after
 * @param lines lines typed by hand: added ({@code before} is null) or taken away
 * @param note  of a command that changes neither, what it did
 * @param costs what was done to the expenses; null — nothing. Such a change is not taken back, another one is made
 * @param correction of what has been received already; null — none. It is not taken back either
 */
public record SupplyChange(int schemaVersion, List<Said> said, List<Typed> lines, String note, SupplyCostChange costs, SupplyCorrected correction) {

    /**
     * Seen only with «Финансы».
     *
     * @param units        whose cost it changed, {@code sold} — of the batch by then
     * @param profitBefore of the sold ones; null — not known
     */
    public record SupplyCostChange(String action, BatchExpense.Kind kind, Long amountMinor, String currency, int units, int sold, Long profitBefore,
                                   Long profitAfter) {
    }

    /**
     * Whole — only with «Финансы».
     *
     * @param about        the goods or the order that was wrong
     * @param was          and {@code became} — by the kind: kopecks of a unit, a rate, units, goods, a supply
     * @param currency     of a price; null — of hryvnias or not a price
     * @param units        whose cost it changed, {@code sold} — of the supply by then
     * @param profitBefore of the sold ones; null — not known
     * @param sales        those it changed
     */
    public record SupplyCorrected(String kind, String about, String was, String became, String currency, int units, int sold, Long profitBefore, Long profitAfter,
                                  List<SupplyCorrectedSale> sales) {
        /** For those who do not see what we pay; null — it was about the money only. */
        public SupplyCorrected withoutMoney() {
            return "QTY".equals(kind) || "GOODS".equals(kind) || "SUPPLY".equals(kind)
                    ? new SupplyCorrected(kind, about, was, became, null, units, sold, null, null, List.of()) : null;
        }
    }

    /** Units of the supply in one order before and after a correction; the order itself and what was paid for it stay as they were. */
    public record SupplyCorrectedSale(String orderId, int unitsBefore, int unitsAfter, Long profitBefore, Long profitAfter) {
    }

    /** @param scope the key of the line or of the order, «supply» or «rate:CNY» */
    public record Said(String scope, Field field, Fact before, Fact after) {
    }

    public record Typed(TypedLine before, TypedLine after) {
    }

    public SupplyChange {
        said = said == null ? List.of() : List.copyOf(said);
        lines = lines == null ? List.of() : List.copyOf(lines);
    }

    public static SupplyChange said(List<Said> said) {
        return new SupplyChange(1, said, null, null, null, null);
    }

    public static SupplyChange note(String note) {
        return new SupplyChange(1, null, null, note, null, null);
    }

    public static SupplyChange corrected(SupplyCorrected what) {
        return new SupplyChange(1, null, null, null, null, what);
    }

    public boolean reversible() {
        return costs == null && correction == null && (!said.isEmpty() || !lines.isEmpty());
    }

    /** The same change in the opposite direction. */
    public SupplyChange back() {
        return new SupplyChange(schemaVersion, said.stream().map(s -> new Said(s.scope, s.field, s.after, s.before)).toList(),
                lines.stream().map(l -> new Typed(l.after, l.before)).toList(), note, null, null);
    }

    /** Tells what we pay. */
    public boolean money() {
        return said.stream().anyMatch(s -> s.field.money());
    }
}
