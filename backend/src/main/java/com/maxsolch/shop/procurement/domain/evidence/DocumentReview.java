package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.Total;
import com.maxsolch.shop.procurement.domain.evidence.Proof.Status;
import com.maxsolch.shop.procurement.domain.evidence.Question.Place;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Document;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Line;
import com.maxsolch.shop.procurement.domain.evidence.Stitch.Item;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The review of one document: its head, its lines, its money and what is still to be asked about them. */
final class DocumentReview {

    private static final Pattern DATE = Pattern.compile("(20\\d\\d)\\D{1,3}(\\d{1,2})\\D{1,3}(\\d{1,2})");

    private final Stitch.Document doc;
    private final ReviewInput in;
    private final LineIdentity.Tools tools;
    /** null — not in the list of the shop. */
    private final Long supplier;
    private final List<Question> questions = new ArrayList<>();
    private final Map<Field, Proof> proofs = new EnumMap<>(Field.class);

    DocumentReview(Stitch.Document doc, ReviewInput in, LineIdentity.Tools tools) {
        this.doc = doc;
        this.in = in;
        this.supplier = supplier();
        this.tools = tools.of(supplier);
    }

    List<Question> questions() {
        return questions;
    }

    /** The goods that were read meet the total printed under them: nothing is missing and nothing is from another order. */
    boolean whole() {
        Document d = run();
        return d.money().total() == Total.EXACT && d.lines().stream().allMatch(l -> l.grossMinor() != null);
    }

    Document run() {
        doc.seams().forEach(s -> questions.add(Questions.repeat(s)));
        String currency = currency();
        BigDecimal rate = "UAH".equals(currency) ? BigDecimal.ONE : currency == null ? null : in.rates().get(currency);
        Map<Item, LineNumbers> numbers = new LinkedHashMap<>();
        Set<String> skipped = new HashSet<>();
        for (Item i : doc.items()) {
            numbers.put(i, LineNumbers.of(i.row(), in.facts()));
            if ("SKIP".equals(in.facts().get(i.key(), Field.STATE, null))) {
                skipped.add(i.key());
            }
        }
        Long total = total();
        Counted counted = counted(numbers, doc.heads(), skipped, total, rate);
        Set<String> explained = Set.of();
        PaidPrice paid = counted.money().invoice().total() == Total.EXACT && complete(numbers) ? null : PaidPrice.of(doc.items(), doc.heads(), numbers);
        if (paid != null) {
            Counted other = counted(paid.numbers(), paid.rest(doc.heads()), skipped, total, rate);
            if (other.money().invoice().total() == Total.EXACT) {
                counted = other;
                numbers = paid.numbers();
                explained = paid.inner();
            }
        }
        if (counted.money().invoice().total() == Total.EXACT && complete(numbers)) {
            explained = explained(explained, counted.money());
            explained.addAll(Adverts.under(doc, pieces(numbers, skipped)));
        }
        boolean whole = holes(explained) && doc.seams().isEmpty();
        List<Item> priced = counted.priced();
        List<InvoiceMoney.Line> lines = counted.lines();
        DocumentMoney money = counted.money();
        boolean complete = complete(numbers);
        boolean printed = numbers.values().stream().allMatch(LineNumbers::printed);
        boolean adds = complete && printed && skipped.isEmpty() && (money.invoice().total() == Total.EXACT || subtotal(lines));
        List<Line> out = new ArrayList<>();
        List<InvoiceMoney.LineMoney> shares = new ArrayList<>();
        for (Item i : doc.items()) {
            int at = priced.indexOf(i);
            LineNumbers n = adds ? numbers.get(i).provenByTotal() : numbers.get(i);
            lines(i, n, at < 0 ? null : money.invoice().lines().get(at), skipped.contains(i.key()), out, shares);
        }
        proveTotal(total, money, complete && whole);
        if (complete && whole) {
            money.open().forEach(a -> questions.add(Questions.belongs(a, out, doc.heads().stream().filter(r -> r.key().equals(a.key()))
                    .map(DocumentMoney::basis).findFirst().orElseThrow())));
        }
        head(Field.SELLER, Kind.SELLER);
        head(Field.ORDER_NO, Kind.ORDER_NO);
        return new Document(doc.key(), said(Field.SELLER, shown(Kind.SELLER)), supplier, said(Field.ORDER_NO, shown(Kind.ORDER_NO)),
                date(said(Field.ORDERED_ON, shown(Kind.DATE))), currency, total, money.amounts(), out, LineParts.shared(money.invoice(), shares),
                Map.copyOf(proofs), totalBasis());
    }

    /** @param priced the items that have money, in the order of {@code lines} */
    private record Counted(List<Item> priced, List<InvoiceMoney.Line> lines, DocumentMoney money) {
    }

    private Counted counted(Map<Item, LineNumbers> numbers, List<Row> heads, Set<String> skipped, Long total, BigDecimal rate) {
        List<Item> priced = doc.items().stream().filter(i -> !skipped.contains(i.key()) && numbers.get(i).grossMinor() != null && numbers.get(i).qty() != null).toList();
        List<InvoiceMoney.Line> lines = new ArrayList<>();
        for (int k = 0; k < priced.size(); k++) {
            LineNumbers n = numbers.get(priced.get(k));
            lines.add(new InvoiceMoney.Line(k, n.qty(), n.grossMinor()));
        }
        return new Counted(priced, lines, DocumentMoney.of(heads, lines, priced.stream().map(Item::key).toList(), total, rate, in.facts(),
                LinePlace.owners(doc.items(), heads)));
    }

    /** 0 — the quantity of some line is not known. */
    private static int pieces(Map<Item, LineNumbers> numbers, Set<String> skipped) {
        List<LineNumbers> bought = numbers.entrySet().stream().filter(e -> !skipped.contains(e.getKey().key())).map(Map.Entry::getValue).toList();
        return bought.stream().anyMatch(n -> n.qty() == null) ? 0 : bought.stream().mapToInt(LineNumbers::qty).sum();
    }

    private static boolean complete(Map<Item, LineNumbers> numbers) {
        return numbers.values().stream().allMatch(n -> n.grossMinor() != null);
    }

    /** One line, or the parts a person divided it into. */
    private void lines(Item i, LineNumbers n, InvoiceMoney.LineMoney money, boolean skip, List<Line> out, List<InvoiceMoney.LineMoney> shares) {
        List<Integer> parts = skip ? List.of() : LineParts.of(i.row(), n, in.facts());
        if (parts.isEmpty()) {
            out.add(line(i, n, money, skip));
            shares.add(money);
            return;
        }
        int from = 1;
        for (int k = 0; k < parts.size(); k++) {
            List<Row> rows = new ArrayList<>(i.rows());
            rows.set(0, LineParts.row(i.row(), k + 1));
            InvoiceMoney.LineMoney share = LineParts.money(money, from, parts.get(k));
            out.add(line(new Item(rows.getFirst().key(), rows), LineParts.numbers(n, from, parts.get(k)), share, false));
            shares.add(share);
            from += parts.get(k);
        }
    }

    /** The one a person chose, or the one with exactly this name. */
    private Long supplier() {
        String chosen = in.facts().get(doc.key(), Field.SUPPLIER, null);
        String name = said(Field.SELLER, shown(Kind.SELLER));
        return chosen != null ? Long.valueOf(chosen) : name == null ? null : in.sellers().get(ReviewInput.seller(name));
    }

    /** The order adds up without a sum printed inside a line and without discounts: it may be an old price or a picture of the goods. */
    private Set<String> explained(Set<String> prices, DocumentMoney money) {
        if (money.amounts().stream().anyMatch(a -> a.kind().takesOff())) {
            return new HashSet<>(prices);
        }
        Set<String> all = new HashSet<>(prices);
        all.addAll(LinePlace.owners(doc.items(), doc.heads().stream().filter(r -> r.kind() == Kind.UNKNOWN).toList()).keySet());
        return all;
    }

    /** @param explained keys of the rows and the places whose meaning became clear from the money */
    private boolean holes(Set<String> explained) {
        boolean closed = true;
        List<Row> clear = doc.heads().stream().filter(r -> explained.contains(r.key())).toList();
        for (ReconciledPage.Hole h : doc.holes()) {
            if (explained.contains(h.key()) || clear.stream().anyMatch(r -> r.pageId().equals(h.pageId()) && r.box().equals(h.box()))) {
                continue;
            }
            String said = in.facts().get(h.key(), Field.HOLE, h.key());
            if (said == null) {
                questions.add(Questions.hole(h));
            }
            closed &= said != null && !Facts.UNKNOWN.equals(said);
        }
        return closed;
    }

    private Line line(Item i, LineNumbers n, InvoiceMoney.LineMoney money, boolean skip) {
        Row r = i.row();
        LineIdentity id = LineIdentity.of(r, in.facts(), tools);
        Map<Field, Proof> p = new EnumMap<>(Field.class);
        String numbersBasis = LineNumbers.basis(Field.QTY, r);
        String nameBasis = LineIdentity.basis(r);
        p.put(Field.QTY, looked(r, n.qtyProof(), numbersBasis));
        p.put(Field.UNIT, looked(r, n.unitProof(), LineNumbers.basis(Field.UNIT, r)));
        p.put(Field.NAME, id.name());
        p.put(Field.PRODUCT, id.productProof());
        Map<Field, String> basis = Map.of(Field.QTY, numbersBasis, Field.UNIT, LineNumbers.basis(Field.UNIT, r), Field.NAME, nameBasis,
                Field.MODEL, nameBasis, Field.COLOR, nameBasis, Field.MARKING, nameBasis, Field.PRODUCT, nameBasis, Field.PRODUCT_REASON, nameBasis);
        Line l = new Line(i.key(), i.places(), r.title().shown(), blank(r.titleRu()), r.variant().shown(), blank(r.variantRu()), n.qty(), n.unitMinor(),
                n.grossMinor(), skip, id.facts(), id.match(), id.product(), p, basis,
                NewCards.suggestion(id.facts(), id.match().near(), tools.matcher()));
        if (!skip) {
            ask(l, id);
            price(l, money, p);
        }
        return l;
    }

    private void ask(Line l, LineIdentity id) {
        for (Field f : List.of(Field.QTY, Field.UNIT)) {
            if (l.proofs().get(f).status() == Status.QUESTION) {
                questions.add(Questions.number(f, l.key(), l.places(), l.proofs().get(f), l.basis().get(f)));
            }
        }
        String basis = l.basis().get(Field.NAME);
        if (id.asks() != null) {
            String why = l.title() == null ? "Название не прочиталось." : "Чтения разошлись: " + String.join(" и ", id.name().conflicts()) + ".";
            questions.add(Questions.name(l, id.asks(), why, basis));
        } else if (id.productProof().status() == Status.QUESTION) {
            questions.add(Questions.product(l, id.code(), id.why(), basis));
        } else if (id.productProof().status() == Status.BLOCKED && !id.differs().isEmpty()) {
            questions.add(Questions.contradiction(l, id.differs(), basis));
        }
    }

    /** The price of one after the discounts, against earlier purchases of the same execution and our own price. */
    private void price(Line l, InvoiceMoney.LineMoney money, Map<Field, Proof> p) {
        if (money == null) {
            return;
        }
        String basis = Fingerprint.of(Field.PRICE_REASON, l.key(), money.netMinor(), money.qty());
        if (money.netMinor() == 0) {
            reason(l, p, Field.FREE_REASON, basis, Questions.free(l, basis));
        } else if (money.netUahMinor() != null && l.product() != null && !l.product().fresh()) {
            ReviewInput.Known known = in.prices().get(LineIdentity.id(l.product()));
            if (known != null) {
                PriceGuard.Decision d = PriceGuard.check(money.netUahMinor() / money.qty(), known.retailMinor(), known.purchases(), in.asOf());
                if (d.verdict() == PriceGuard.Verdict.ASK) {
                    reason(l, p, Field.PRICE_REASON, basis, Questions.price(l, d, basis));
                }
            }
        }
    }

    private void reason(Line l, Map<Field, Proof> p, Field f, String basis, Question q) {
        String said = in.facts().get(l.key(), f, basis);
        if (said == null) {
            questions.add(q);
        }
        p.put(f, Proof.of(f, said == null ? Status.QUESTION : Facts.UNKNOWN.equals(said) ? Status.BLOCKED : Status.MANUAL, said, "reason"));
    }

    /** One look of a person at the whole line («совпадает со скрином») stands for every value the readings agree on. */
    private Proof looked(Row r, Proof p, String basis) {
        String said = in.facts().get(r.key(), p.field(), basis);
        if (Facts.UNKNOWN.equals(said)) {
            return Proof.of(p.field(), Status.BLOCKED, p.value(), "put-aside");
        }
        return p;
    }

    private Long total() {
        String said = in.facts().get(doc.key(), Field.TOTAL, totalBasis());
        if (said != null) {
            return Printed.money(said);
        }
        Set<Long> all = totals();
        return all.size() == 1 ? all.iterator().next() : null;
    }

    private Set<Long> totals() {
        Set<Long> all = new HashSet<>();
        doc.heads().stream().filter(r -> r.kind() == Kind.TOTAL).forEach(r -> all.addAll(r.amount().values(Printed::money)));
        return all;
    }

    private String totalBasis() {
        return Fingerprint.of(Field.TOTAL, doc.heads().stream().filter(r -> r.kind() == Kind.TOTAL).map(r -> Fingerprint.of(r.amount())).toList());
    }

    /** The goods without discounts are printed apart and equal the sum of the lines. */
    private boolean subtotal(List<InvoiceMoney.Line> lines) {
        long sum = lines.stream().mapToLong(InvoiceMoney.Line::grossMinor).sum();
        return doc.heads().stream().filter(r -> r.kind() == Kind.SUBTOTAL && r.amount().twice()).map(r -> r.amount().only(Printed::money))
                .anyMatch(v -> Objects.equals(v, sum));
    }

    /** Asked last: a wrong line explains a wrong total, and it is the line that must be corrected. */
    private void proveTotal(Long total, DocumentMoney money, boolean ready) {
        String said = in.facts().get(doc.key(), Field.TOTAL, totalBasis());
        List<Place> places = doc.heads().stream().filter(r -> r.kind() == Kind.TOTAL).map(r -> new Place(r.pageId(), r.box())).toList();
        Total state = money.invoice().total();
        if (state == Total.EXACT || state == Total.ROUNDED) {
            proofs.put(Field.TOTAL, Proof.of(Field.TOTAL, said == null ? Status.PROVEN : Status.MANUAL, total, state == Total.EXACT ? "adds-up" : "rounding"));
            return;
        }
        if (state == Total.MISSING && said != null) {
            boolean aside = Facts.UNKNOWN.equals(said);
            proofs.put(Field.TOTAL, Proof.of(Field.TOTAL, aside ? Status.BLOCKED : Status.MANUAL, null, "no-total"));
            return;
        }
        String why = state == Total.MISSING ? totals().isEmpty() ? "Итог заказа не нашёлся." : "Итог прочитан по-разному."
                : "Позиции не сходятся с итогом: разница " + BigDecimal.valueOf(money.invoice().differenceMinor(), 2).toPlainString() + ".";
        proofs.put(Field.TOTAL, Proof.of(Field.TOTAL, said == null ? Status.QUESTION : Status.BLOCKED, total, "does-not-add"));
        boolean numbersOpen = questions.stream().anyMatch(q -> q.code() == QuestionCode.Q8);
        if (ready && money.open().isEmpty() && said == null && !numbersOpen) {
            questions.add(Questions.total(doc.key(), places, why, totalBasis()));
        }
    }

    private String currency() {
        String said = in.facts().get(doc.key(), Field.CURRENCY, null);
        Set<String> seen = new HashSet<>();
        doc.heads().forEach(r -> add(seen, r.currency(), r.raw()));
        doc.items().forEach(i -> add(seen, i.row().currency(), i.row().unit().shown()));
        String c = said != null ? said : seen.size() == 1 ? seen.iterator().next() : null;
        proofs.put(Field.CURRENCY, Proof.of(Field.CURRENCY, said != null ? Status.MANUAL : c != null ? Status.PROVEN : Status.QUESTION, c, "sign"));
        if (c == null && !doc.items().isEmpty()) {
            questions.add(Questions.currency(doc.key(), doc.items().getFirst().places()));
        }
        return c;
    }

    private static void add(Set<String> seen, String code, String text) {
        String c = Printed.currency(code) != null ? Printed.currency(code) : Printed.currency(text);
        if (c != null) {
            seen.add(c);
        }
    }

    /** The seller and the order number do not stop the work: a missing one is shown as missing. */
    private void head(Field f, Kind k) {
        String said = in.facts().get(doc.key(), f, null);
        boolean same = doc.heads().stream().filter(r -> r.kind() == k).map(Stitch::name).distinct().count() <= 1;
        String v = said != null ? said : shown(k);
        proofs.put(f, Proof.of(f, said != null ? Status.MANUAL : v == null || !same ? Status.UNCONFIRMED : Status.PROVEN, v, v == null ? "not-read" : "readings-agree"));
    }

    private String shown(Kind k) {
        return doc.heads().stream().filter(r -> r.kind() == k).map(r -> r.amount().shown() != null ? r.amount().shown() : r.raw())
                .filter(Objects::nonNull).findFirst().map(s -> k == Kind.ORDER_NO ? SupplyOrderKey.number(s) : s).orElse(null);
    }

    private String said(Field f, String read) {
        String s = in.facts().get(doc.key(), f, null);
        return s == null ? read : s;
    }

    private static LocalDate date(String s) {
        Matcher m = DATE.matcher(s == null ? "" : s);
        try {
            return m.find() ? LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))) : null;
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
