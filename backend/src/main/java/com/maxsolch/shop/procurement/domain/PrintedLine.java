package com.maxsolch.shop.procurement.domain;

/** What the paper says about a {@link SupplyLine}. */
public final class PrintedLine {

    /** The words of the document. */
    public record Words(String title, String titleRu, String variant, String variantRu) {
    }

    /** In the currency of the document and in UAH; anything may be unknown yet. */
    public record Sums(Integer qty, Long unit, Long gross, long discount, Long net, Long netUah) {
    }

    private PrintedLine() {
    }
}
