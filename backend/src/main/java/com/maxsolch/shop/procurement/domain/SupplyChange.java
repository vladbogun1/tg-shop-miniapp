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
 */
public record SupplyChange(int schemaVersion, List<Said> said, List<Typed> lines, String note, SupplyCostChange costs) {

    /**
     * Seen only with «Финансы».
     *
     * @param units        whose cost it changed, {@code sold} — of the batch by then
     * @param profitBefore of the sold ones; null — not known
     */
    public record SupplyCostChange(String action, BatchExpense.Kind kind, Long amountMinor, String currency, int units, int sold, Long profitBefore,
                                   Long profitAfter) {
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
        return new SupplyChange(1, said, null, null, null);
    }

    public static SupplyChange note(String note) {
        return new SupplyChange(1, null, null, note, null);
    }

    public boolean reversible() {
        return costs == null && (!said.isEmpty() || !lines.isEmpty());
    }

    /** The same change in the opposite direction. */
    public SupplyChange back() {
        return new SupplyChange(schemaVersion, said.stream().map(s -> new Said(s.scope, s.field, s.after, s.before)).toList(),
                lines.stream().map(l -> new Typed(l.after, l.before)).toList(), note, null);
    }

    /** Tells what we pay. */
    public boolean money() {
        return said.stream().anyMatch(s -> s.field.money());
    }
}
