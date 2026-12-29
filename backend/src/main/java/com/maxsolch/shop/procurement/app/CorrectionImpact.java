package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.app.CorrectionStep.Righted;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectedRow;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionPreview;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostRow;
import com.maxsolch.shop.procurement.domain.SaleImpact;
import com.maxsolch.shop.procurement.domain.SaleImpact.SupplyOrderSold;
import com.maxsolch.shop.procurement.domain.SaleImpact.SupplySoldNow;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCorrectedSale;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What a correction has changed: the goods and the sales of the supply before it and after. */
@Component
class CorrectionImpact {

    static final SupplyCorrectionPreview NOTHING = new SupplyCorrectionPreview(null, null, null, null, List.of(), 0, 0, null, null, List.of(), List.of(), null);

    record Seen(List<SupplyCostRow> goods, SupplySoldNow sales) {
        /** Of two supplies: an order may have units of both. */
        Seen and(Seen other) {
            Map<String, SupplyOrderSold> orders = new TreeMap<>(byOrder(sales));
            other.sales.orders().forEach(o -> orders.merge(o.orderId(), o, (a, b) -> new SupplyOrderSold(a.orderId(), a.units() + b.units(),
                    a.revenueMinor() + b.revenueMinor(), a.costMinor() == null || b.costMinor() == null ? null : (Long) (a.costMinor() + b.costMinor()))));
            return new Seen(Stream.concat(goods.stream(), other.goods.stream()).toList(),
                    new SupplySoldNow(sales.reserved() + other.sales.reserved(), List.copyOf(orders.values())));
        }
    }

    private final SupplyCostLook look;
    private final ExpenseBasis basis;
    private final SaleImpact sales;

    CorrectionImpact(SupplyCostLook look, ExpenseBasis basis, SaleImpact sales) {
        this.look = look;
        this.basis = basis;
        this.sales = sales;
    }

    /** Everything written so far is flushed. */
    Seen now(Supply s, List<SupplyLine> own) {
        return new Seen(look.view(s, basis.of(s.getBatchId(), own), own).rows(), sales.now(s.getBatchId()));
    }

    SupplyCorrectionPreview between(Seen before, Seen after, Righted what, Instant expires) {
        return new SupplyCorrectionPreview(null, expires, what.was(), what.became(), rows(before.goods(), after.goods()),
                after.sales().orders().stream().mapToInt(SupplyOrderSold::units).sum(), after.sales().reserved(), profit(before.sales()), profit(after.sales()),
                sold(before.sales(), after.sales()), what.warnings(), what.price());
    }

    private static List<SupplyCorrectedRow> rows(List<SupplyCostRow> before, List<SupplyCostRow> after) {
        Map<String, SupplyCostRow> was = before.stream().collect(Collectors.toMap(CorrectionImpact::place, Function.identity()));
        Map<String, SupplyCostRow> now = after.stream().collect(Collectors.toMap(CorrectionImpact::place, Function.identity()));
        return Stream.concat(after.stream(), before.stream().filter(r -> !now.containsKey(place(r)))).map(r -> row(r, was.get(place(r)), now.get(place(r))))
                .filter(r -> r.cameBefore() != r.cameAfter() || !Objects.equals(r.purchaseBefore(), r.purchaseAfter()) || !Objects.equals(r.unitBefore(), r.unitAfter()))
                .toList();
    }

    private static String place(SupplyCostRow r) {
        return r.lineId() + "|" + r.goods();
    }

    private static SupplyCorrectedRow row(SupplyCostRow face, SupplyCostRow was, SupplyCostRow now) {
        return new SupplyCorrectedRow(face.lineId(), face.goods(), face.title(), face.variant(), face.picture(), was == null ? 0 : was.came(), now == null ? 0 : now.came(),
                was == null ? null : was.purchaseMinor(), now == null ? null : now.purchaseMinor(), was == null ? null : was.unitAfterMinor(),
                now == null ? null : now.unitAfterMinor());
    }

    private static Long profit(SupplySoldNow s) {
        return s.orders().stream().allMatch(o -> o.costMinor() != null) ? (Long) s.orders().stream().mapToLong(SupplyOrderSold::profitMinor).sum() : null;
    }

    private static List<SupplyCorrectedSale> sold(SupplySoldNow before, SupplySoldNow after) {
        Map<String, SupplyOrderSold> was = byOrder(before);
        Map<String, SupplyOrderSold> now = byOrder(after);
        return Stream.concat(was.keySet().stream(), now.keySet().stream()).distinct().sorted().filter(o -> !Objects.equals(was.get(o), now.get(o)))
                .map(o -> new SupplyCorrectedSale(o, units(was.get(o)), units(now.get(o)), profit(was.get(o)), profit(now.get(o)))).toList();
    }

    private static Map<String, SupplyOrderSold> byOrder(SupplySoldNow s) {
        return s.orders().stream().collect(Collectors.toMap(SupplyOrderSold::orderId, Function.identity(), (a, b) -> a, TreeMap::new));
    }

    private static int units(SupplyOrderSold o) {
        return o == null ? 0 : o.units();
    }

    private static Long profit(SupplyOrderSold o) {
        return o == null ? (Long) 0L : o.profitMinor();
    }
}
