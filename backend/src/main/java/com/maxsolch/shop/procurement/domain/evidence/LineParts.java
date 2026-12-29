package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.LineMoney;
import com.maxsolch.shop.procurement.domain.evidence.Proof.Status;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;
import com.maxsolch.shop.procurement.domain.receiving.ExactUnitCosts;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * One line of an order divided into several: «10 шт.» of the paper are 7 of one card and 3 of another. The parts take the units of
 * the line one after another and every unit keeps its price, so the parts add up to the line to the kopeck. The division is said about a
 * number: when the number turns out to be another one, the line is whole again.
 */
public final class LineParts {

    public static final int MOST = 50;
    private static final char OF = '/';

    private LineParts() {
    }

    /** @param no from 1 */
    public static String key(String line, int no) {
        return line + OF + no;
    }

    public static boolean part(String key) {
        return key.indexOf(OF) > 0;
    }

    /** The line a part is of; a line that is not a part — itself. */
    public static String whole(String key) {
        return part(key) ? key.substring(0, key.lastIndexOf(OF)) : key;
    }

    /** The number of a part among those of {@code line}; 0 — it is not one of them. */
    public static int no(String line, String key) {
        String no = part(key) && whole(key).equals(line) ? key.substring(line.length() + 1) : "";
        return no.matches("\\d{1,6}") ? Integer.parseInt(no) : 0;
    }

    public static String basis(int qty) {
        return "qty:" + qty;
    }

    public static String text(List<Integer> parts) {
        return parts.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    /** Do the parts make up {@code qty} units. */
    public static boolean fit(List<Integer> parts, int qty) {
        return parts.size() > 1 && parts.size() <= MOST && parts.stream().allMatch(p -> p != null && p > 0)
                && parts.stream().mapToLong(Integer::longValue).sum() == qty;
    }

    /** What the units {@code from … from + count - 1} of a line cost; null — the line has no sum yet. */
    public static Long sum(Long lineMinor, int lineQty, int from, int count) {
        return lineMinor == null ? null
                : (Long) ExactUnitCosts.groups(lineMinor, lineQty, from, count).stream().mapToLong(ExactUnitCosts.Group::totalMinor).sum();
    }

    /** Empty — the line is not divided, or its numbers are still a question. */
    static List<Integer> of(Row r, LineNumbers n, Facts facts) {
        String said = n.qty() == null ? null : facts.get(r.key(), Field.SPLIT, basis(n.qty()));
        if (said == null || n.grossMinor() == null || open(n.qtyProof(), r, facts) || open(n.unitProof(), r, facts)) {
            return List.of();
        }
        return Arrays.stream(said.split(",")).map(Integer::valueOf).toList();
    }

    private static boolean open(Proof p, Row r, Facts facts) {
        return p.status() == Status.QUESTION || Facts.UNKNOWN.equals(facts.get(r.key(), p.field(), LineNumbers.basis(p.field(), r)));
    }

    static Row row(Row r, int no) {
        return new Row(key(r.key(), no), r.pageId(), r.kind(), r.box(), r.raw(), r.title(), r.titleRu(), r.variant(), r.variantRu(), r.sku(), r.qty(),
                r.setSize(), r.unit(), r.total(), r.amount(), r.currency(), r.scope(), r.included(), r.cutTop(), r.cutBottom(), r.one(), r.disputed(), r.looked());
    }

    static LineNumbers numbers(LineNumbers n, int from, int count) {
        return new LineNumbers(count, n.unitMinor(), sum(n.grossMinor(), n.qty(), from, count), n.qtyProof(), n.unitProof(), n.printed());
    }

    static LineMoney money(LineMoney m, int from, int count) {
        if (m == null) {
            return null;
        }
        long gross = sum(m.grossMinor(), m.qty(), from, count);
        long net = sum(m.netMinor(), m.qty(), from, count);
        return new LineMoney(m.id(), count, gross, gross - net, net, sum(m.netUahMinor(), m.qty(), from, count));
    }

    /** The document with the sums of its parts instead of the sums of the divided lines. */
    static InvoiceMoney.Invoice shared(InvoiceMoney.Invoice i, List<LineMoney> lines) {
        List<LineMoney> own = new ArrayList<>();
        lines.stream().filter(Objects::nonNull)
                .forEach(m -> own.add(new LineMoney(own.size(), m.qty(), m.grossMinor(), m.discountMinor(), m.netMinor(), m.netUahMinor())));
        return new InvoiceMoney.Invoice(List.copyOf(own), i.goodsMinor(), i.netMinor(), i.chargesMinor(), i.payableMinor(), i.differenceMinor(), i.total(),
                i.netUahMinor(), i.problems());
    }
}
