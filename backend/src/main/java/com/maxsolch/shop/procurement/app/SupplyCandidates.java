package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopCard;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyCandidate;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Candidate;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Match;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.ShopItem;
import com.maxsolch.shop.procurement.domain.evidence.ParsedVariant;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyMemoryStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** «Выбрать другую карточку»: the search over the whole shop, hidden and archived cards too, with what each differs in from the order. */
@Service
public class SupplyCandidates {

    private static final int SHOWN = 40;
    private static final int QUERY_MAX = 100;
    private static final int BEFORE = 3;

    private final SupplyLineRepository lines;
    private final ProcurementCatalog catalog;
    private final SupplyOffers offers;
    private final SupplyMemoryStore memory;

    public SupplyCandidates(SupplyLineRepository lines, ProcurementCatalog catalog, SupplyOffers offers, SupplyMemoryStore memory) {
        this.lines = lines;
        this.catalog = catalog;
        this.offers = offers;
        this.memory = memory;
    }

    /** Any goods of the shop by name: what turned up in a box and is not in the order. There is nothing to compare it with. */
    @Transactional(readOnly = true)
    public List<SupplyCandidate> named(String q) {
        if (q == null || q.isBlank()) {
            return List.of();
        }
        List<ShopCard> cards = catalog.all();
        List<ShopItem> found = named(q, offers.of(cards), cards);
        Map<UUID, String> pictures = catalog.pictures(found.stream().map(ShopItem::productId).collect(Collectors.toSet()));
        Map<UUID, ShopCard> byId = cards.stream().collect(Collectors.toMap(ShopCard::id, Function.identity()));
        return found.stream().map(o -> new SupplyCandidate(SupplyQueries.shopCard(byId.get(o.productId()), o.variantId(), pictures.get(o.productId()),
                Set.of(), false), Set.of(), Set.of(), false)).toList();
    }

    /** @param q every word must be in the name; empty — the closest to the line */
    @Transactional(readOnly = true)
    public List<SupplyCandidate> search(long supplyId, long lineId, String q) {
        SupplyLine l = lines.findById(lineId).filter(x -> x.getSupplyId() == supplyId).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        List<ShopCard> cards = catalog.all();
        ParsedVariant words = offers.line(l.getTitleOriginal(), l.getVariantOriginal());
        List<ShopItem> all = offers.of(cards);
        List<ShopItem> before = before(l, all);
        List<ShopItem> found = q == null || q.isBlank()
                ? Stream.concat(before.stream(), closest(offers.match(l.getTitleOriginal(), l.getVariantOriginal(), cards)).stream()).distinct().toList() : named(q, all, cards);
        Set<UUID> ids = found.stream().map(ShopItem::productId).collect(Collectors.toSet());
        Map<UUID, String> pictures = catalog.pictures(ids);
        Map<UUID, ShopCard> byId = cards.stream().collect(Collectors.toMap(ShopCard::id, Function.identity()));
        return found.stream().map(o -> {
            Candidate c = offers.compare(words, o);
            return new SupplyCandidate(SupplyQueries.shopCard(byId.get(o.productId()), o.variantId(), pictures.get(o.productId()), c.missing(), c.close()),
                    offers.differences(words, o), c.doubts(), before.contains(o));
        }).toList();
    }

    /** What the same words were taken for in the former orders: a shortened name says too little to find the card by it. */
    private List<ShopItem> before(SupplyLine l, List<ShopItem> all) {
        if (l.getTitleOriginal() == null) {
            return List.of();
        }
        String variant = l.getVariantOriginal() == null ? "" : l.getVariantOriginal();
        String apart = ReviewInput.words(l.getTitleOriginal(), variant);
        String together = ReviewInput.words(l.getTitleOriginal() + variant, "");
        return memory.before().stream().filter(b -> b.variant() == null ? together.equals(ReviewInput.words(b.title(), "")) : apart.equals(ReviewInput.words(b.title(), b.variant())))
                .flatMap(b -> all.stream().filter(o -> !o.archived() && o.productId().equals(b.card().productId()) && Objects.equals(o.variantId(), b.card().variantId())))
                .distinct().limit(BEFORE).toList();
    }

    private static List<ShopItem> closest(Match m) {
        return Stream.concat(m.candidates().stream(), m.near().stream()).map(Candidate::offer).toList();
    }

    private static List<ShopItem> named(String q, List<ShopItem> all, List<ShopCard> cards) {
        List<String> wanted = List.of(q.strip().substring(0, Math.min(QUERY_MAX, q.strip().length())).toLowerCase(Locale.ROOT).split("\\s+"));
        Map<String, String> names = new HashMap<>();
        cards.forEach(c -> {
            names.put(c.id() + "/null", c.title().toLowerCase(Locale.ROOT));
            c.variants().forEach(v -> names.put(c.id() + "/" + v.id(), (c.title() + " " + v.name()).toLowerCase(Locale.ROOT)));
        });
        return all.stream().filter(o -> wanted.stream().allMatch(names.get(o.productId() + "/" + o.variantId())::contains))
                .sorted(java.util.Comparator.comparing(ShopItem::archived).thenComparing(o -> names.get(o.productId() + "/" + o.variantId()))).limit(SHOWN).toList();
    }
}
