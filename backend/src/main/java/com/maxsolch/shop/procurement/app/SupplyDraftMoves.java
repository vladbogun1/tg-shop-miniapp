package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.DraftGoods;
import com.maxsolch.shop.procurement.domain.LineBasis;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.reading.Readings;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Whole orders of a draft go to another draft together with their pictures and with all that was said about them. Both are reviewed
 * again, and the orders must come out exactly as they were: whatever the two supplies contradict each other about stops it.
 */
@Component
class SupplyDraftMoves {

    private static final Pattern PICTURE = Pattern.compile("^p(\\d+)");

    /** What an order comes to; the net sum may only become known by a move, not change. */
    private record Order(String orderNo, Long payable, int lines, int units, Long net) {
    }

    private final SupplyDocumentRepository documents;
    private final SupplyLineRepository lines;
    private final SupplyReview review;
    private final SupplyJson json;
    private final Clock clock;

    SupplyDraftMoves(SupplyDocumentRepository documents, SupplyLineRepository lines, SupplyReview review, SupplyJson json, Clock clock) {
        this.documents = documents;
        this.lines = lines;
        this.review = review;
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param chosen documents of {@code from}; when nothing is left there, it is not reviewed and keeps what it knew
     * @param fresh  {@code to} was made for these orders
     * @return keys of the facts about the supply as a whole that {@code to} took over
     */
    List<String> move(Supply from, Supply to, Set<Long> chosen, boolean fresh) {
        List<SupplyDocument> here = documents.lockOf(from.getId());
        List<SupplyDocument> there = documents.lockOf(to.getId());
        SupplyDetails own = details(from);
        SupplyDetails other = details(to);
        requireQuiet(from, own, here);
        requireQuiet(to, other, there);
        List<SupplyDocument> go = here.stream().filter(d -> chosen.contains(d.getId())).toList();
        Set<Long> files = go.stream().flatMap(d -> json.read(d.getFileManifest(), SupplyPages.class).pages().stream()).map(p -> p.fileId()).collect(Collectors.toSet());
        requireWhole(from, here, chosen, files);
        boolean manual = go.stream().anyMatch(d -> DraftGoods.TYPED.equals(key(d)));
        if (manual && there.stream().anyMatch(d -> DraftGoods.TYPED.equals(key(d)))) {
            throw conflict(DraftGoods.TYPED);
        }
        DraftGoods goods = DraftGoods.of(own, chosen, files, manual);
        if (goods.crossed()) {
            throw new DomainException.Conflict(SupplyError.WHOLE_ORDER);
        }
        List<String> took = new ArrayList<>();
        SupplyDetails next = rates(own, common(own, other, fresh, took), go, took).take(goods);
        Map<String, Order> before = orders(from);
        before.putAll(orders(to));

        Instant now = clock.instant();
        lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(from.getId()).stream().filter(l -> chosen.contains(l.getDocumentId()))
                .forEach(l -> l.movesTo(to.getId(), now));
        go.forEach(d -> d.movesTo(to.getId(), now));
        documents.flush();                                              // the numbers of the orders are looked for with plain SQL
        boolean left = go.size() < here.size();
        if (left) {
            review.run(from, own.give(goods));
        }
        review.run(to, next);
        Map<String, Order> after = left ? orders(from) : new HashMap<>();
        after.putAll(orders(to));
        requireSame(before, after);
        return took;
    }

    /** Nothing is being read or prepared: its answer would come to a supply the goods have left. */
    private void requireQuiet(Supply s, SupplyDetails d, List<SupplyDocument> docs) {
        if (!s.getPhase().draft()) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
        if (s.getPhase() == Supply.Phase.READING || docs.stream().anyMatch(x -> x.isReadingActive() || json.read(x.getReadings(), Readings.class).next() != null)) {
            throw new DomainException.Conflict(SupplyError.READING_RUNNING);
        }
        if (d.cards().busy()) {
            throw new DomainException.Conflict(SupplyError.CARDS_BUSY);
        }
    }

    /** An order made of two uploads, or two orders on one: none of them can be left behind. */
    private void requireWhole(Supply s, List<SupplyDocument> docs, Set<Long> chosen, Set<Long> files) {
        Map<Long, String> orders = new HashMap<>();
        docs.stream().filter(d -> key(d) != null).forEach(d -> orders.put(d.getId(), key(d)));
        Map<Long, Set<Long>> seen = new HashMap<>();
        orders.forEach((id, key) -> picture(key, seen.computeIfAbsent(id, x -> new HashSet<>())));
        lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(s.getId()).forEach(l -> json.read(l.getFacts(), LineBasis.class).places()
                .forEach(p -> picture(p.pageId(), seen.computeIfAbsent(l.getDocumentId(), x -> new HashSet<>()))));
        boolean torn = seen.entrySet().stream().anyMatch(e -> e.getValue().stream().anyMatch(f -> files.contains(f) != chosen.contains(e.getKey())));
        if (torn) {
            throw new DomainException.Conflict(SupplyError.WHOLE_ORDER);
        }
    }

    private static void picture(String key, Set<Long> into) {
        Matcher m = PICTURE.matcher(key == null ? "" : key);
        if (m.find()) {
            into.add(Long.valueOf(m.group(1)));
        }
    }

    /** What is said about the whole supply is true for both, or is said about one of them only. */
    private static SupplyDetails common(SupplyDetails own, SupplyDetails other, boolean fresh, List<String> took) {
        Map<String, Fact> add = new HashMap<>();
        for (Field f : List.of(Field.ON_HAND, Field.FREIGHT, Field.FREIGHT_DUE)) {
            Fact mine = own.said().said(Facts.SUPPLY, f);
            Fact its = other.said().said(Facts.SUPPLY, f);
            if (Objects.equals(value(mine), value(its))) {
                continue;
            }
            // goods on hand and goods on the way are never one supply; a freight nobody has spoken of is taken over
            if (!fresh && (f == Field.ON_HAND || mine != null && its != null)) {
                throw conflict(f.name());
            }
            if (mine != null) {
                add.put(Facts.key(Facts.SUPPLY, f), mine);
            }
        }
        took.addAll(add.keySet());
        return other.with(add);
    }

    private static String value(Fact f) {
        return f == null ? null : f.value();
    }

    /** A supply has one rate of a currency. */
    private static SupplyDetails rates(SupplyDetails own, SupplyDetails to, List<SupplyDocument> go, List<String> took) {
        SupplyDetails next = to;
        for (String c : go.stream().map(SupplyDocument::getCurrency).filter(c -> c != null && !"UAH".equals(c)).collect(Collectors.toSet())) {
            BigDecimal mine = SupplyReview.rate(own, c);
            BigDecimal its = SupplyReview.rate(to, c);
            if (mine != null && its != null && mine.compareTo(its) != 0) {
                throw conflict(Field.RATE.name());
            }
            if (mine == null || its != null) {
                continue;
            }
            Fact typed = own.said().said(Facts.rate(c), Field.RATE);
            if (typed != null) {
                took.add(Facts.key(Facts.rate(c), Field.RATE));
                next = next.with(Map.of(took.getLast(), typed));
            }
            if (own.rates().get(c) != null) {
                next = next.rate(c, own.rates().get(c));
            }
        }
        return next;
    }

    private Map<String, Order> orders(Supply s) {
        Map<Long, List<SupplyLine>> byOrder = lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(s.getId()).stream()
                .filter(l -> l.getState() == SupplyLine.State.ACTIVE).collect(Collectors.groupingBy(SupplyLine::getDocumentId));
        Map<String, Order> out = new HashMap<>();
        for (SupplyDocument d : documents.findBySupplyIdOrderById(s.getId())) {
            if (key(d) != null) {
                List<SupplyLine> own = byOrder.getOrDefault(d.getId(), List.of());
                Long net = own.stream().anyMatch(l -> l.getNetUahMinor() == null) ? null : (Long) own.stream().mapToLong(SupplyLine::getNetUahMinor).sum();
                out.put(key(d), new Order(d.getOrderNo(), d.getPayableMinor(), own.size(),
                        own.stream().mapToInt(l -> l.getQtyOrdered() == null ? 0 : l.getQtyOrdered()).sum(), net));
            }
        }
        return out;
    }

    private static void requireSame(Map<String, Order> before, Map<String, Order> after) {
        boolean same = before.keySet().equals(after.keySet()) && before.entrySet().stream().allMatch(e -> {
            Order was = e.getValue();
            Order is = after.get(e.getKey());
            return was.equals(new Order(is.orderNo, is.payable, is.lines, is.units, was.net == null ? null : is.net));
        });
        if (!same) {
            throw conflict("ORDERS");
        }
    }

    private static DomainException conflict(String what) {
        return new DomainException.Conflict(SupplyError.MERGE_CONFLICT).withDetails(Map.of("what", what));
    }

    String key(SupplyDocument d) {
        return json.read(d.getEvidence(), OrderEvidence.class).key();
    }

    private SupplyDetails details(Supply s) {
        return json.read(s.getDetails(), SupplyDetails.class);
    }
}
