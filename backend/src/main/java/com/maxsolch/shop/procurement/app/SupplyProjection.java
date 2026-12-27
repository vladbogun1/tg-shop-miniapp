package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.LineBasis;
import com.maxsolch.shop.procurement.domain.LineProof;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.Supplier;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDetails.Tally;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyDocument.OrderHead;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney.LineMoney;
import com.maxsolch.shop.procurement.domain.evidence.Question;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Blocker;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Document;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Line;
import com.maxsolch.shop.procurement.domain.evidence.SupplyOrderKey;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.infra.SupplierRepository;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyLookups;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Writes the result of a review into the rows of the supply. An upload is a row of {@code supply_documents} already; the orders
 * found on its pictures take that row first and new rows after it. A line keeps its row, and so its number, while it is found at
 * the same place of the same order.
 */
@Component
class SupplyProjection {

    private static final Pattern STRIP = Pattern.compile("s\\d+$");
    /** A shorter «number» is a counter of the page and repeats by itself. */
    private static final int ORDER_NO_LEAST = 6;
    private static final int ORDER_NO_MOST = 160;

    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final SupplierRepository suppliers;
    private final SupplyLookups lookups;
    private final SupplyJson json;
    private final Clock clock;

    SupplyProjection(SupplyDocumentRepository documents, SupplyLineRepository lines, SupplierRepository suppliers, SupplyLookups lookups,
                     SupplyJson json, Clock clock) {
        this.documents = documents;
        this.lines = lines;
        this.suppliers = suppliers;
        this.lookups = lookups;
        this.json = json;
        this.clock = clock;
    }

    /** @param reading some pictures are still being read for the first time */
    void write(Supply s, List<SupplyDocument> rows, SupplyDetails details, ReviewResult r, boolean reading) {
        Instant now = clock.instant();
        Map<Document, SupplyDocument> placed = place(s, rows, r.documents(), now);
        List<SupplyLine> before = lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(s.getId());
        dropGone(rows, placed, before, now);
        List<Question> questions = new ArrayList<>();
        Set<String> taken = new HashSet<>();
        placed.forEach((d, row) -> head(s, d, row, details, questions, taken, now));
        questions.addAll(r.questions());
        List<Blocker> blockers = new ArrayList<>(r.blockers());
        if (!questions.isEmpty() && !blockers.contains(Blocker.QUESTIONS)) {
            blockers.add(Blocker.QUESTIONS);
        }
        placed.forEach((d, row) -> lines(d, row, before, now));
        describe(s, placed, details.reviewed(questions, blockers, tally(r.documents())));
        s.draftIs(reading ? Supply.Phase.READING : Supply.Phase.REVIEW);
    }

    /** The same order goes to the row it had; otherwise to the upload its pictures came with; otherwise to a new one. */
    private Map<Document, SupplyDocument> place(Supply s, List<SupplyDocument> rows, List<Document> found, Instant now) {
        List<SupplyDocument> free = new ArrayList<>(rows);
        Map<Document, SupplyDocument> placed = new LinkedHashMap<>();
        for (Document d : found) {
            take(free, placed, d, row -> d.key().equals(evidence(row).key()));
        }
        for (Document d : found) {
            String file = d.lines().stream().flatMap(l -> l.places().stream()).map(p -> p.pageId()).filter(Objects::nonNull)
                    .map(p -> STRIP.matcher(p).replaceFirst("")).findFirst().orElse(null);
            take(free, placed, d, row -> files(row).stream().anyMatch(f -> ("p" + f.fileId()).equals(file)));
        }
        for (Document d : found) {
            take(free, placed, d, row -> files(row).isEmpty());
        }
        for (Document d : found) {
            placed.computeIfAbsent(d, x -> documents.save(rows.isEmpty()
                    ? SupplyDocument.of(s.getId(), Objects.requireNonNullElse(s.getOwnerId(), 0L), SupplyDocument.State.REVIEW, null, now)
                    : SupplyDocument.follower(rows.getFirst(), now)));
        }
        Map<Document, SupplyDocument> inOrder = new LinkedHashMap<>();
        found.forEach(d -> inOrder.put(d, placed.get(d)));
        return inOrder;
    }

    private static void take(List<SupplyDocument> free, Map<Document, SupplyDocument> placed, Document d, java.util.function.Predicate<SupplyDocument> fits) {
        if (!placed.containsKey(d)) {
            free.stream().filter(fits).findFirst().ifPresent(row -> {
                free.remove(row);
                placed.put(d, row);
            });
        }
    }

    /** Pictures without an order stay as they are, for reading again; an order that is no longer there goes away with its lines. */
    private void dropGone(List<SupplyDocument> rows, Map<Document, SupplyDocument> placed, List<SupplyLine> before, Instant now) {
        Map<Long, Set<String>> kept = new HashMap<>();
        placed.forEach((d, row) -> kept.put(row.getId(), d.lines().stream().map(Line::key).collect(java.util.stream.Collectors.toSet())));
        lines.deleteAll(before.stream().filter(l -> !kept.getOrDefault(l.getDocumentId(), Set.of()).contains(l.getSourceKey())).toList());
        lines.flush();
        for (SupplyDocument row : rows) {
            if (kept.containsKey(row.getId())) {
                continue;
            }
            if (files(row).isEmpty()) {
                documents.delete(row);
            } else {
                row.reviewed(OrderHead.NONE, json.write(OrderEvidence.NONE),
                        row.isReadingActive() ? SupplyDocument.State.READING : SupplyDocument.State.EXCLUDED, now);
            }
        }
        rows.stream().filter(row -> kept.containsKey(row.getId())).forEach(row -> row.orderLive(false));
        // the number of an order is free before another row takes it
        documents.flush();
    }

    private void head(Supply s, Document d, SupplyDocument row, SupplyDetails details, List<Question> questions, Set<String> taken, Instant now) {
        String orderNo = d.orderNo() == null ? null : d.orderNo().strip().substring(0, Math.min(ORDER_NO_MOST, d.orderNo().strip().length()));
        Long supplier = supplier(d, details.said());
        byte[] key = SupplyOrderKey.of(supplier, orderNo);
        Long twin = twin(s, orderNo, key);
        boolean live = twin == null && (key == null || taken.add(HexFormat.of().formatHex(key)));
        if (twin != null) {
            String basis = twin + "|" + orderNo;
            Fact said = details.said().said(d.key(), Field.SAME_ORDER);
            if (said == null || !basis.equals(said.basis())) {
                questions.add(Question.sameOrder(d.key(), orderNo, twin, basis));
            }
        }
        OrderEvidence e = new OrderEvidence(1, d.key(), d.seller(), d.totalMinor(), d.totalBasis(), d.proofs(), d.amounts(), List.copyOf(d.money().problems()), twin);
        BigDecimal rate = "UAH".equals(d.currency()) || d.currency() == null ? null : SupplyReview.rate(details, d.currency());
        boolean typed = d.currency() != null && details.said().said(Facts.rate(d.currency()), Field.RATE) != null;
        SupplyDetails.DayRate official = d.currency() == null ? null : details.rates().get(d.currency());
        row.reviewed(new OrderHead(supplier, orderNo, key, live, d.orderedOn(), d.currency(), rate,
                rate == null || typed ? null : official.on(), rate == null ? null : typed ? "MANUAL" : "NBU", d.money().goodsMinor(),
                d.money().payableMinor(), d.money().chargesMinor()), json.write(e), SupplyDocument.State.REVIEW, now);
    }

    /** The supplier a person chose, or the one with exactly this name. */
    private Long supplier(Document d, Facts said) {
        Fact chosen = said.said(d.key(), Field.SUPPLIER);
        if (chosen != null) {
            return Long.valueOf(chosen.value());
        }
        return d.seller() == null ? null : suppliers.findAll().stream().filter(x -> same(x.getName(), d.seller())).map(Supplier::getId).findFirst().orElse(null);
    }

    private static boolean same(String a, String b) {
        return a != null && a.strip().toLowerCase(Locale.ROOT).equals(b.strip().toLowerCase(Locale.ROOT));
    }

    private Long twin(Supply s, String orderNo, byte[] key) {
        String bare = orderNo == null ? "" : orderNo.toUpperCase(Locale.ROOT).replaceAll("[^0-9A-Z]", "");
        return bare.length() < ORDER_NO_LEAST && key == null ? null
                : lookups.sameOrder(bare.length() < ORDER_NO_LEAST ? null : bare, key, s.getId()).orElse(null);
    }

    private void lines(Document d, SupplyDocument row, List<SupplyLine> before, Instant now) {
        Map<String, SupplyLine> old = new HashMap<>();
        before.stream().filter(l -> l.getDocumentId() == row.getId()).forEach(l -> old.put(l.getSourceKey(), l));
        Map<Long, LineMoney> money = new HashMap<>();
        d.money().lines().forEach(m -> money.put(m.id(), m));
        long priced = 0;
        List<SupplyLine> out = new ArrayList<>();
        for (int i = 0; i < d.lines().size(); i++) {
            Line l = d.lines().get(i);
            LineMoney m = l.skipped() || l.grossMinor() == null ? null : money.get(priced++);
            SupplyLine x = old.getOrDefault(l.key(), null);
            if (x == null) {
                x = SupplyLine.of(row.getSupplyId(), row.getId(), l.key(), now);
            }
            x.reviewed(i + 1, l.skipped() ? SupplyLine.State.SKIPPED : SupplyLine.State.ACTIVE,
                    new SupplyLine.Words(l.title(), l.titleRu(), l.variant(), l.variantRu()),
                    new SupplyLine.Sums(l.qty(), l.unitMinor(), l.grossMinor(), m == null ? 0 : m.discountMinor(), m == null ? null : m.netMinor(),
                            m == null ? null : m.netUahMinor()),
                    json.write(new LineBasis(1, l.places(), l.basis())),
                    json.write(new LineProof(1, l.proofs(), l.match().candidates().stream().map(LineProof.Card::of).toList(),
                            l.match().near().stream().map(LineProof.Card::of).toList())), now);
            ReviewResult.Choice c = l.product();
            x.means(c == null ? SupplyLine.Link.OPEN : c.fresh() ? SupplyLine.Link.NEW : SupplyLine.Link.CHOSEN, c == null ? null : c.productId(),
                    c == null ? null : c.variantId());
            out.add(x);
        }
        lines.saveAll(out);
    }

    private static Tally tally(List<Document> docs) {
        List<Line> all = docs.stream().flatMap(d -> d.lines().stream()).filter(l -> !l.skipped()).toList();
        boolean known = !docs.isEmpty() && docs.stream().allMatch(d -> !d.money().lines().isEmpty() && d.money().lines().stream().allMatch(m -> m.netUahMinor() != null))
                && all.stream().allMatch(l -> l.grossMinor() != null);
        Long net = known ? docs.stream().flatMap(d -> d.money().lines().stream()).mapToLong(LineMoney::netUahMinor).sum() : null;
        return new Tally(all.size(), all.stream().mapToInt(l -> l.qty() == null ? 0 : l.qty()).sum(),
                (int) all.stream().filter(l -> !l.settled()).count(), (int) all.stream().filter(l -> l.product() != null && l.product().fresh()).count(), net);
    }

    /** What the lists and the head of the supply show. */
    private void describe(Supply s, Map<Document, SupplyDocument> placed, SupplyDetails d) {
        Long supplier = placed.values().stream().map(SupplyDocument::getSupplierId).distinct().count() == 1
                ? placed.values().iterator().next().getSupplierId() : null;
        String seller = placed.keySet().stream().map(Document::seller).filter(Objects::nonNull).findFirst().orElse(null);
        headline(s, d, seller, supplier);
    }

    /** The facts of the supply itself; they may be changed when the goods no longer are. */
    void headline(Supply s, SupplyDetails d, String seller, Long supplier) {
        String title = value(d, Field.TITLE);
        String due = value(d, Field.FREIGHT_DUE);
        String freight = value(d, Field.FREIGHT);
        s.describe(title != null ? title : seller != null ? cut(seller) : s.getTitle(), supplier, value(d, Field.ON_HAND) != null,
                freight == null ? Supply.Freight.UNKNOWN : Supply.Freight.valueOf(freight), due == null ? null : java.time.LocalDate.parse(due),
                json.write(d));
    }

    private static String value(SupplyDetails d, Field f) {
        Fact said = d.said().said(Facts.SUPPLY, f);
        return said == null ? null : said.value();
    }

    private static String cut(String s) {
        return s.length() > 255 ? s.substring(0, 255) : s;
    }

    private OrderEvidence evidence(SupplyDocument row) {
        return json.read(row.getEvidence(), OrderEvidence.class);
    }

    private List<SupplyPages.Picture> files(SupplyDocument row) {
        return json.read(row.getFileManifest(), SupplyPages.class).pages();
    }
}
