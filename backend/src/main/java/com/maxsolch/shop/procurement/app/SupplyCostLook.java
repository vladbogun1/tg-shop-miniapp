package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.util.Money;
import com.maxsolch.shop.procurement.app.BoxGoods.Face;
import com.maxsolch.shop.procurement.app.ExpenseBasis.Basis;
import com.maxsolch.shop.procurement.app.SupplyCostPlan.Spent;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostAction;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostCommand;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostExpense;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostFile;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostImpact;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostPreview;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostRow;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostView;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.domain.BatchExpenseFile;
import com.maxsolch.shop.procurement.domain.CostSheet;
import com.maxsolch.shop.procurement.domain.CostSheet.Cost;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Laid;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Portion;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Spread;
import com.maxsolch.shop.procurement.domain.SaleImpact;
import com.maxsolch.shop.procurement.domain.SaleImpact.Impact;
import com.maxsolch.shop.procurement.domain.PreorderBatchItem;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyCostGap;
import com.maxsolch.shop.procurement.domain.SupplyClosing;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.BatchExpenseFileRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** How the calculation of the costs looks to a person: now, and after a change of it. */
@Component
class SupplyCostLook {

    private final SupplyCostGaps gaps;
    private final BoxGoods names;
    private final SaleImpact sales;
    private final BatchExpenseFileRepository files;
    private final ReceiptTokens tokens;
    private final SupplyJson json;
    private final Clock clock;

    SupplyCostLook(SupplyCostGaps gaps, BoxGoods names, SaleImpact sales, BatchExpenseFileRepository files, ReceiptTokens tokens, SupplyJson json, Clock clock) {
        this.gaps = gaps;
        this.names = names;
        this.sales = sales;
        this.files = files;
        this.tokens = tokens;
        this.json = json;
        this.clock = clock;
    }

    SupplyCostView view(Supply s, Basis b, List<SupplyLine> own) {
        SupplyCostPlan p = SupplyCostPlan.of(b, null);
        CostSheet sheet = p.after();
        Map<Long, List<SupplyCostFile>> papers = b.expenses().isEmpty() ? Map.of() : files.findByExpenseIdInOrderByIdAsc(b.expenses().stream().map(BatchExpense::getId).toList())
                .stream().collect(Collectors.groupingBy(BatchExpenseFile::getExpenseId, Collectors.mapping(SupplyCostLook::file, Collectors.toList())));
        List<SupplyCostExpense> all = IntStream.range(0, b.expenses().size())
                .mapToObj(i -> expense(b.expenses().get(i), p.spent().get(i), sheet.laid().get(i), papers)).toList();
        return new SupplyCostView(s.getCostRev(), b.batch().getCurrency(), s.getFreightState(), s.getFreightDue(), s.isFreightClosed(), gaps.of(s, b, p.spent(), sheet),
                sheet.purchaseMinor(), sheet.extraMinor() + sheet.leftMinor(), sheet.lostMinor(),
                SupplyClosing.lostMinor(json.read(s.getDetails(), SupplyDetails.class).closings(), own), sheet.leftMinor(), sheet.roundingMinor(), all, rows(b, p, own));
    }

    SupplyCostPreview preview(Supply s, Basis b, List<SupplyLine> own, SupplyCostPlan p, SupplyCostCommand c) {
        Set<SupplyCostGap> open = gaps.of(s, b, p.spent(), p.after());
        Laid laid = p.place() < 0 ? null : p.after().laid().get(p.place());
        SupplyCostPreview now = new SupplyCostPreview(null, clock.instant().plus(ReceiptTokens.LIFE), open, p.duplicate(), p.after().belowZero(),
                laid == null ? null : laid.method(), total(p.before()), total(p.after()), p.after().leftMinor(), rows(b, p, own), impact(s, b, p));
        boolean possible = (!now.duplicate() || c.again()) && (!now.belowZero() || c.belowZero()) && (c.action() != SupplyCostAction.CLOSE || open.isEmpty());
        return !possible ? now : new SupplyCostPreview(tokens.token(state(s, c, now), now.expires()), now.expires(), open, now.duplicate(), now.belowZero(),
                now.method(), now.totalBeforeMinor(), now.totalAfterMinor(), now.leftMinor(), now.rows(), now.impact());
    }

    /** What the person agreed to: the change and what every unit costs after it. A sale made meanwhile changes nothing here. */
    String state(Supply s, SupplyCostCommand c, SupplyCostPreview p) {
        return "costs|" + s.getId() + "|" + s.getCostRev() + "|" + json.write(Arrays.asList(c.action(), c.expenseId(), c.terms(), p.gaps(), p.method(),
                p.rows().stream().map(r -> Arrays.asList(r.lineId(), r.goods(), r.units(), r.came(), r.extraAfterMinor(), r.unitAfterMinor())).toList()));
    }

    private static long total(CostSheet x) {
        return x.purchaseMinor() + x.extraMinor() + x.leftMinor();
    }

    private SupplyCostImpact impact(Supply s, Basis b, SupplyCostPlan p) {
        int units = IntStream.range(0, p.after().costs().size()).filter(i -> !Objects.equals(p.before().costs().get(i).unitMinor(), p.after().costs().get(i).unitMinor()))
                .map(i -> p.after().costs().get(i).good().portion().qty()).sum();
        Map<Long, Long> costs = new HashMap<>();
        p.after().costs().stream().filter(x -> x.good().portion().receiptId() != null).forEach(x -> costs.put(x.good().portion().receiptId(), x.unitMinor()));
        Impact i = b.receipts().isEmpty() ? Impact.NONE : sales.of(s.getBatchId(), costs);
        return new SupplyCostImpact(units, i.sold(), i.reserved(), i.profitBefore(), i.profitAfter());
    }

    /** One row of the page: units of a line that are the same goods. */
    private record Place(long lineId, String goods) {
    }

    /** One row for a line of the order, whatever boxes and groups of equal price it came in. */
    private List<SupplyCostRow> rows(Basis b, SupplyCostPlan p, List<SupplyLine> own) {
        Map<Long, SupplyLine> lines = own.stream().collect(Collectors.toMap(SupplyLine::getId, l -> l));
        Map<Long, String> came = b.receipts().stream().collect(Collectors.toMap(PreorderBatchItem::getId, BoxGoods::key));
        Map<String, Face> faces = names.faces(Stream.concat(own.stream().map(BoxGoods::key), came.values().stream()).toList());
        Map<Place, List<Integer>> places = new LinkedHashMap<>();
        own.forEach(l -> places.put(new Place(l.getId(), BoxGoods.key(l)), new ArrayList<>()));
        IntStream.range(0, p.after().costs().size()).forEach(i -> {
            Portion x = p.after().costs().get(i).good().portion();
            SupplyLine l = lines.get(x.lineId());
            String goods = x.receiptId() != null ? came.get(x.receiptId()) : l == null ? null : BoxGoods.key(l);
            places.computeIfAbsent(new Place(x.lineId(), goods), k -> new ArrayList<>()).add(i);
        });
        Laid laid = p.place() < 0 ? null : p.after().laid().get(p.place());
        return places.entrySet().stream().filter(e -> !e.getValue().isEmpty())
                .map(e -> row(e.getKey(), lines.get(e.getKey().lineId()), faces, e.getValue().stream().map(p.before().costs()::get).toList(),
                        e.getValue().stream().map(p.after().costs()::get).toList(), laid == null ? 0 : e.getValue().stream().mapToLong(laid.shares()::get).sum())).toList();
    }

    private static SupplyCostRow row(Place place, SupplyLine l, Map<String, Face> faces, List<Cost> before, List<Cost> after, long share) {
        Face f = place.goods() == null ? null : faces.get(place.goods());
        String title = f != null ? f.title() : l == null ? null : l.getTitleRu() != null ? l.getTitleRu() : l.getTitleOriginal();
        List<Portion> parts = after.stream().map(c -> c.good().portion()).toList();
        boolean priced = after.stream().allMatch(c -> c.good().priced());
        int units = parts.stream().mapToInt(Portion::qty).sum();
        return new SupplyCostRow(String.valueOf(place.lineId()), place.goods(), title, f == null ? null : f.variant(), f == null ? null : f.picture(), units,
                parts.stream().filter(x -> x.receiptId() != null).mapToInt(Portion::qty).sum(), parts.getFirst().weightG(),
                priced ? (Long) parts.stream().mapToLong(Portion::valueMinor).sum() : null, extra(before), extra(after), share,
                unit(before, priced, units), unit(after, priced, units));
    }

    private static long extra(List<Cost> all) {
        return all.stream().mapToLong(Cost::extraMinor).sum();
    }

    private static Long unit(List<Cost> all, boolean priced, int units) {
        return !priced || units == 0 ? null : Money.quotient(all.stream().mapToLong(Cost::totalMinor).sum(), units);
    }

    private static SupplyCostFile file(BatchExpenseFile f) {
        return new SupplyCostFile(String.valueOf(f.getId()), f.getFileName(), f.getContentType(), f.getSizeBytes());
    }

    private static SupplyCostExpense expense(BatchExpense e, Spent x, Laid laid, Map<Long, List<SupplyCostFile>> papers) {
        Spread s = x.spread();
        return new SupplyCostExpense(String.valueOf(e.getId()), x.kind(), x.amountMinor(), x.currency(), x.rate() == null ? null : x.rate().stripTrailingZeros().toPlainString(),
                ExpenseBasis.uah(e), x.spentOn(), x.note(), e.getCreatedBy(), e.getCreatedAt(), s.method(), laid == null ? null : laid.method(),
                s.lines().stream().sorted().map(String::valueOf).toList(),
                s.weights().entrySet().stream().collect(Collectors.toMap(w -> String.valueOf(w.getKey()), Map.Entry::getValue)),
                s.compensates() == null ? null : String.valueOf(s.compensates()), s.document() == null ? null : String.valueOf(s.document()), x.charge(),
                papers.getOrDefault(e.getId(), List.of()));
    }
}
