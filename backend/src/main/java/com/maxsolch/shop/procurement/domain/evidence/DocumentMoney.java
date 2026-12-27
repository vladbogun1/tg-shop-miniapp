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
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The discounts and fees of a document and what they belong to. When a row does not say whether the printed sums
 * already have it, all the ways are tried; the only one that meets the printed total is the truth, otherwise a person
 * is asked. Goods are never dropped or added to meet the total.
 *
 * @param open rows to ask about
 */
record DocumentMoney(List<AmountRow> amounts, List<AmountRow> open, Invoice invoice) {

    static final String ORDER = "ORDER";
    static final String DELIVERY = "DELIVERY";
    static final String INCLUDED = "INCLUDED";
    private static final int TRIED = 6;

    /** @param lines the lines with money, in the order of the document; {@code id} = its number there */
    static DocumentMoney of(List<Row> heads, List<InvoiceMoney.Line> lines, List<String> keys, Long total, BigDecimal rate, Facts facts) {
        List<AmountRow> fixed = new ArrayList<>();
        List<AmountRow> unknown = new ArrayList<>();
        for (Row r : heads) {
            Long amount = r.amount().only(Printed::money);
            if (amount == null || amount == 0 || !(r.kind().takesOff() || r.kind().charges())) {
                continue;
            }
            String said = facts.get(r.key(), Field.BELONGS, basis(r));
            String belongs = said != null ? said : Boolean.TRUE.equals(r.included()) ? INCLUDED : null;
            AmountRow row = new AmountRow(r.key(), r.kind(), r.raw(), amount, belongs, new Place(r.pageId(), r.box()));
            (said == null ? unknown : fixed).add(row);
        }
        List<AmountRow> plain = with(fixed, unknown.stream().map(a -> a.belongs() == null ? as(a, counted(a)) : a).toList());
        Invoice asPrinted = invoice(plain, lines, keys, total, rate);
        if (unknown.isEmpty() || asPrinted.total() == Total.EXACT) {
            return new DocumentMoney(plain, List.of(), asPrinted);
        }
        List<List<AmountRow>> exact = total == null || unknown.size() > TRIED ? List.of() : ways(fixed, unknown, lines, keys, total, rate);
        if (exact.size() == 1) {
            return new DocumentMoney(exact.getFirst(), List.of(), invoice(exact.getFirst(), lines, keys, total, rate));
        }
        if (asPrinted.total() == Total.ROUNDED) {
            return new DocumentMoney(plain, List.of(), asPrinted);
        }
        return new DocumentMoney(with(fixed, unknown), unknown, asPrinted);
    }

    static String basis(Row r) {
        return Fingerprint.of(Field.BELONGS, r.kind(), r.amount());
    }

    private static List<List<AmountRow>> ways(List<AmountRow> fixed, List<AmountRow> unknown, List<InvoiceMoney.Line> lines, List<String> keys,
                                             Long total, BigDecimal rate) {
        List<List<AmountRow>> exact = new ArrayList<>();
        for (int mask = 0; mask < 1 << unknown.size(); mask++) {
            List<AmountRow> way = new ArrayList<>(fixed);
            for (int i = 0; i < unknown.size(); i++) {
                way.add(as(unknown.get(i), (mask >> i & 1) == 1 ? INCLUDED : counted(unknown.get(i))));
            }
            if (invoice(way, lines, keys, total, rate).total() == Total.EXACT) {
                exact.add(way);
            }
        }
        return exact;
    }

    private static Invoice invoice(List<AmountRow> amounts, List<InvoiceMoney.Line> lines, List<String> keys, Long total, BigDecimal rate) {
        List<Discount> discounts = new ArrayList<>();
        List<Charge> charges = new ArrayList<>();
        Map<String, Long> ids = new HashMap<>();
        for (int i = 0; i < keys.size(); i++) {
            ids.put(keys.get(i), (long) i);
        }
        for (AmountRow a : amounts) {
            if (INCLUDED.equals(a.belongs()) || a.belongs() == null || Facts.UNKNOWN.equals(a.belongs())) {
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

    private static String counted(AmountRow a) {
        return a.kind().charges() ? DELIVERY : ORDER;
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
