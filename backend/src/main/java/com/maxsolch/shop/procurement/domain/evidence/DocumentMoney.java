package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Charge;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Discount;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Invoice;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Total;
import com.maxsolch.shop.procurement.domain.evidence.Question.Place;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.AmountRow;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The discounts and fees of a document and what they belong to. When a row does not say whether the printed sums
 * already have it, all the ways are tried; the only one that meets the printed total is the truth, otherwise a person
 * is asked. When no way comes near the total, the mistake is elsewhere, and asking about the discounts would only mislead.
 * Goods are never dropped or added to meet the total.
 *
 * @param open rows to ask about
 */
record DocumentMoney(List<AmountRow> amounts, List<AmountRow> open, Invoice invoice) {

    static final String ORDER = "ORDER";
    static final String DELIVERY = "DELIVERY";
    static final String INCLUDED = "INCLUDED";
    private static final int TRIED = 6;
    private static final Set<String> LINE = Set.of("item", "line", "unit");

    /**
     * @param lines  the lines with money, in the order of the document; {@code id} = its number there
     * @param owners the line a sum is printed at, {@link LinePlace#owners}
     */
    static DocumentMoney of(List<Row> heads, List<InvoiceMoney.Line> lines, List<String> keys, Long total, BigDecimal rate, Facts facts,
                            Map<String, String> owners) {
        List<AmountRow> fixed = new ArrayList<>();
        List<AmountRow> unknown = new ArrayList<>();
        Set<String> nowhere = new HashSet<>();
        for (Row r : heads) {
            Long amount = r.amount().only(Printed::money);
            if (amount == null || amount == 0 || !(r.kind().takesOff() || r.kind().charges())) {
                continue;
            }
            String said = facts.get(r.key(), Field.BELONGS, basis(r));
            String belongs = said != null ? said : Boolean.TRUE.equals(r.included()) ? INCLUDED : null;
            AmountRow row = new AmountRow(r.key(), r.kind(), r.raw(), amount, belongs, new Place(r.pageId(), r.box()));
            (said == null ? unknown : fixed).add(row);
            if (said == null && r.kind().takesOff() && ofLine(r) && lines.size() > 1 && !keys.contains(owners.get(r.key()))) {
                nowhere.add(r.key());
            }
        }
        List<AmountRow> plain = with(fixed, unknown.stream().map(a -> a.belongs() == null ? as(a, counted(a, owners)) : a).toList());
        Invoice asPrinted = invoice(plain, lines, keys, total, rate);
        if (unknown.isEmpty() || asPrinted.total() == Total.EXACT && !spread(plain, nowhere)) {
            return new DocumentMoney(plain, List.of(), asPrinted);
        }
        boolean tried = total != null && unknown.size() <= TRIED;
        List<Way> near = tried ? near(fixed, unknown, lines, keys, total, rate, owners) : List.of();
        List<List<AmountRow>> exact = near.stream().filter(w -> w.total() == Total.EXACT).map(Way::amounts).toList();
        if (exact.size() == 1 && !spread(exact.getFirst(), nowhere)) {
            return new DocumentMoney(exact.getFirst(), List.of(), invoice(exact.getFirst(), lines, keys, total, rate));
        }
        if (asPrinted.total() == Total.ROUNDED && !spread(plain, nowhere) || tried && near.isEmpty()) {
            return new DocumentMoney(plain, List.of(), asPrinted);
        }
        return new DocumentMoney(with(fixed, unknown), unknown, asPrinted);
    }

    static String basis(Row r) {
        return Fingerprint.of(Field.BELONGS, r.kind(), r.amount());
    }

    private record Way(List<AmountRow> amounts, Total total) {
    }

    /** The ways to count the unknown rows that meet the printed total, to the cent or but for the supplier's rounding. */
    private static List<Way> near(List<AmountRow> fixed, List<AmountRow> unknown, List<InvoiceMoney.Line> lines, List<String> keys,
                                  Long total, BigDecimal rate, Map<String, String> owners) {
        List<Way> near = new ArrayList<>();
        for (int mask = 0; mask < 1 << unknown.size(); mask++) {
            List<AmountRow> way = new ArrayList<>(fixed);
            for (int i = 0; i < unknown.size(); i++) {
                way.add(as(unknown.get(i), (mask >> i & 1) == 1 ? INCLUDED : counted(unknown.get(i), owners)));
            }
            Total met = invoice(way, lines, keys, total, rate).total();
            if (met != Total.DIFFERENT) {
                near.add(new Way(way, met));
            }
        }
        return near;
    }

    private static Invoice invoice(List<AmountRow> amounts, List<InvoiceMoney.Line> lines, List<String> keys, Long total, BigDecimal rate) {
        List<Discount> discounts = new ArrayList<>();
        List<Charge> charges = new ArrayList<>();
        Map<String, Long> ids = new HashMap<>();
        for (int i = 0; i < keys.size(); i++) {
            ids.put(keys.get(i), (long) i);
        }
        for (AmountRow a : amounts) {
            if (!a.counts()) {
                continue;
            }
            if (a.kind().charges()) {
                charges.add(new Charge(a.key(), a.amountMinor()));
            } else {
                Long line = ids.get(a.belongs());
                discounts.add(new Discount(a.key(), line == null ? Set.of() : Set.of(line), a.amountMinor(), false));
            }
        }
        return InvoiceMoney.calculate(lines, discounts, charges, total, rate);
    }

    /** The total is met, but a discount of one line went to all of them: which line became cheaper is not seen. */
    private static boolean spread(List<AmountRow> amounts, Set<String> nowhere) {
        return amounts.stream().anyMatch(a -> nowhere.contains(a.key()) && ORDER.equals(a.belongs()));
    }

    private static String counted(AmountRow a, Map<String, String> owners) {
        return a.kind().charges() ? DELIVERY : owners.getOrDefault(a.key(), ORDER);
    }

    /** The reader saw it at a line, not under the goods. */
    private static boolean ofLine(Row r) {
        return r.scope() != null && LINE.contains(r.scope().strip().toLowerCase(java.util.Locale.ROOT));
    }

    private static AmountRow as(AmountRow a, String belongs) {
        return new AmountRow(a.key(), a.kind(), a.text(), a.amountMinor(), belongs, a.place());
    }

    private static List<AmountRow> with(List<AmountRow> a, List<AmountRow> b) {
        List<AmountRow> out = new ArrayList<>(a);
        out.addAll(b);
        return List.copyOf(out);
    }
}
