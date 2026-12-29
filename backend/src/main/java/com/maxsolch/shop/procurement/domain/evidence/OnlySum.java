package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A marketplace may print one sum under the goods («Сума 3 товарів»), and a reader calls it the sum of the goods as easily as
 * the total. The only sum of a picture may be the total; whoever asks must check that the goods meet it to the cent.
 */
final class OnlySum {

    /** The words that say themselves that something is still to be added or taken off. */
    private static final Pattern BEFORE = Pattern.compile("商品总价|商品金额|商品合计|总价|总额|小计|sub-?\\s?total|items? total|без доставки|до скидки|(вартість|сума) товар|(стоимость|сумма) товар|проміжн|промежуточн",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private OnlySum() {
    }

    /** The same rows, where the only sum of a picture is called its total; the same list when there is no such picture. */
    static List<Row> asTotal(List<Row> rows) {
        if (rows.stream().anyMatch(r -> changes(r, rows))) {
            return rows;
        }
        List<Row> out = new ArrayList<>(rows);
        rows.stream().map(Row::pageId).distinct().forEach(page -> {
            Row sum = only(rows.stream().filter(r -> page.equals(r.pageId())).toList());
            if (sum != null) {
                out.set(out.indexOf(sum), sum.as(Kind.TOTAL));
            }
        });
        return out;
    }

    private static Row only(List<Row> page) {
        List<Row> sums = page.stream().filter(r -> r.kind() == Kind.SUBTOTAL && !r.amount().empty()).toList();
        if (sums.size() != 1) {
            return null;
        }
        Row sum = sums.getFirst();
        List<Row> after = page.subList(page.indexOf(sum) + 1, page.size());
        boolean more = page.stream().anyMatch(r -> money(r) && r.kind() == Kind.TOTAL) || after.stream().anyMatch(Row::item);
        boolean clear = sum.amount().twice() && sum.amount().only(Printed::money) != null && !BEFORE.matcher(Objects.toString(sum.raw(), "")).find();
        return more || !clear ? null : sum;
    }

    /** Delivery, a discount or an unclear sum, on any picture: something is paid besides the sum of the goods. */
    private static boolean changes(Row r, List<Row> rows) {
        return money(r) && (r.kind().takesOff() || r.kind().charges() || r.kind() == Kind.UNKNOWN)
                && (r.kind().charges() || rows.stream().noneMatch(i -> i.item() && LinePlace.inside(r, i)));
    }

    /** The goods meet the sum at the prices without the sums inside the lines: a smaller sum there may still be to take off. */
    static boolean before(Stitch.Document d) {
        long goods = 0;
        boolean less = false;
        for (Stitch.Item i : d.items()) {
            Row r = i.row();
            Long unit = r.unit().only(Printed::money);
            Integer qty = r.qty().only(Printed::count);
            Long line = unit != null && qty != null ? Long.valueOf(unit * qty) : r.total().only(Printed::money);
            if (line == null) {
                return true;
            }
            goods += line;
            less |= d.heads().stream().anyMatch(h -> (h.kind().takesOff() || h.kind() == Kind.UNKNOWN) && i.rows().stream().anyMatch(x -> LinePlace.inside(h, x))
                    && h.amount().values(Printed::money).stream().anyMatch(v -> v < line));
        }
        long met = goods;
        return less && d.heads().stream().anyMatch(h -> h.kind() == Kind.TOTAL && h.amount().values(Printed::money).contains(met));
    }

    private static boolean money(Row r) {
        return !r.amount().empty();
    }
}
