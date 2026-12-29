package com.maxsolch.shop.procurement.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.catalog.app.CatalogDirectory;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopCard;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyCardLine;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyNewCard;
import com.maxsolch.shop.procurement.domain.RetailPrice;
import com.maxsolch.shop.procurement.domain.SupplyCards.CardAnswer;
import com.maxsolch.shop.procurement.domain.SupplyCards.Work;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyEdit.Target;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CardGroup;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a card that is not in the shop yet consists of. The word of a person stands above the offer of the AI, the offer above the
 * words of the order; to take the word back is to return to the offer.
 */
@Component
class SupplyCardValues {

    private static final List<SupplyEdit> FIELDS = Stream.of(SupplyEdit.values()).filter(e -> e.target() == Target.CARD).toList();
    private static final List<SupplyEdit> TO_SHOW = List.of(SupplyEdit.CARD_TITLE, SupplyEdit.CARD_CATEGORY, SupplyEdit.CARD_PRICE, SupplyEdit.CARD_PHOTOS);

    private final CatalogDirectory directory;
    private final ObjectMapper mapper;

    SupplyCardValues(CatalogDirectory directory, ObjectMapper mapper) {
        this.directory = directory;
        this.mapper = mapper;
    }

    /** An empty string — nothing. */
    String value(SupplyEdit e, CardGroup g, SupplyDetails d) {
        Facts.Fact said = d.said().said(Facts.card(g.key()), e.field());
        if (said != null) {
            return said.value();
        }
        String offered = offered(e, offer(g.key(), d));
        return offered.isEmpty() && e == SupplyEdit.CARD_TITLE ? g.title() : offered;
    }

    /** What of the AI may be used; null — nothing. */
    CardAnswer offer(String key, SupplyDetails d) {
        return foreign(key, d) ? null : last(key, d);
    }

    /**
     * The AI has described other goods: the person named another section of the shop or another brand. Its name, text, characteristics and
     * photos are then of those goods too, so none of them is taken until the card is prepared again.
     */
    private boolean foreign(String key, SupplyDetails d) {
        CardAnswer o = last(key, d);
        if (o == null) {
            return false;
        }
        Facts.Fact category = d.said().said(Facts.card(key), SupplyEdit.CARD_CATEGORY.field());
        Facts.Fact brand = d.said().said(Facts.card(key), SupplyEdit.CARD_BRAND.field());
        var said = category == null ? null : directory.snapshot().root(category.value());
        var offered = o.categoryId() == null ? null : directory.snapshot().root(o.categoryId());
        return said != null && offered != null && !said.id().equals(offered.id())
                || brand != null && !letters(brand.value()).isEmpty() && o.brand() != null && !letters(o.brand()).isEmpty()
                && !letters(brand.value()).equals(letters(o.brand()));
    }

    private static CardAnswer last(String key, SupplyDetails d) {
        Work w = d.cards().works().get(key);
        return w == null ? null : w.offer();
    }

    private static String letters(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** The goods may be put only on the last level of the categories. */
    boolean leaf(String categoryId) {
        var snapshot = directory.snapshot();
        return snapshot.category(categoryId) != null && snapshot.isLeaf(categoryId);
    }

    /** null — not an object of characteristics. */
    Map<String, Object> specs(String json) {
        try {
            return mapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    List<SupplyNewCard> of(SupplyDetails d, List<SupplyLine> lines, Collection<ShopCard> shop, boolean finance) {
        Map<String, SupplyLine> byKey = lines.stream().collect(Collectors.toMap(SupplyLine::getSourceKey, Function.identity(), (a, b) -> a));
        Map<String, Integer> titles = new HashMap<>();
        shop.forEach(c -> titles.merge(plain(c.title()), 1, Integer::sum));
        d.cards().groups().stream().filter(g -> g.productId() == null).forEach(g -> titles.merge(plain(value(SupplyEdit.CARD_TITLE, g, d)), 1, Integer::sum));
        return d.cards().groups().stream().map(g -> card(g, d, byKey, titles, finance)).toList();
    }

    private SupplyNewCard card(CardGroup g, SupplyDetails d, Map<String, SupplyLine> lines, Map<String, Integer> titles, boolean finance) {
        List<SupplyLine> own = g.lines().stream().map(m -> lines.get(m.line())).filter(Objects::nonNull).toList();
        List<SupplyCardLine> members = g.lines().stream().filter(m -> lines.containsKey(m.line()))
                .map(m -> new SupplyCardLine(String.valueOf(lines.get(m.line()).getId()), m.line(), m.variant())).toList();
        if (g.productId() != null) {
            return new SupplyNewCard(g.key(), g.productId().toString(), members, Map.of(), Set.of(), Map.of(), Map.of(), null, null, null, List.of(), null,
                    Set.of(), false, false, null);
        }
        Map<SupplyEdit, String> values = new EnumMap<>(SupplyEdit.class);
        FIELDS.forEach(e -> values.put(e, value(e, g, d)));
        Set<SupplyEdit> typed = FIELDS.stream().filter(e -> d.said().said(Facts.card(g.key()), e.field()) != null)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(SupplyEdit.class)));
        Set<SupplyEdit> missing = TO_SHOW.stream().filter(e -> values.get(e).isEmpty()).collect(Collectors.toCollection(() -> EnumSet.noneOf(SupplyEdit.class)));
        String category = values.get(SupplyEdit.CARD_CATEGORY);
        Map<String, Object> specs = values.get(SupplyEdit.CARD_SPECS).isEmpty() ? Map.of() : specs(values.get(SupplyEdit.CARD_SPECS));
        if (!category.isEmpty() && !directory.snapshot().missingRequired(category, specs).isEmpty()) {
            missing.add(SupplyEdit.CARD_SPECS);
        }
        Work w = d.cards().works().get(g.key());
        CardAnswer o = w == null ? null : w.offer();
        return new SupplyNewCard(g.key(), null, members, values, typed, offers(o), offers(w == null ? null : w.previous()), w == null ? null : w.state(),
                w == null || w.job() == null ? null : w.job().toString(), w == null ? null : w.error(), o == null || o.sources() == null ? List.of() : o.sources(),
                o == null ? null : o.notes(), missing, titles.get(plain(values.get(SupplyEdit.CARD_TITLE))) > 1, foreign(g.key(), d),
                finance ? suggested(own) : null);
    }

    /** One price for the whole card, so the dearest variant decides; null — some line has no price yet. */
    static Long suggested(List<SupplyLine> own) {
        boolean known = !own.isEmpty() && own.stream().allMatch(l -> l.getNetUahMinor() != null && l.getQtyOrdered() != null);
        return !known ? null : own.stream().mapToLong(l -> RetailPrice.suggested(Math.round(l.getNetUahMinor() / (double) l.getQtyOrdered()))).max().getAsLong();
    }

    private Map<SupplyEdit, String> offers(CardAnswer o) {
        Map<SupplyEdit, String> out = new EnumMap<>(SupplyEdit.class);
        FIELDS.stream().filter(e -> !offered(e, o).isEmpty()).forEach(e -> out.put(e, offered(e, o)));
        return out;
    }

    private String offered(SupplyEdit e, CardAnswer o) {
        if (o == null) {
            return "";
        }
        String v = switch (e) {
            case CARD_TITLE -> o.title() == null ? null : o.title().get("ru");
            case CARD_CATEGORY -> o.categoryId();
            case CARD_BRAND -> o.brand();
            case CARD_TEXT -> o.description() == null ? null : o.description().get("ru");
            case CARD_SPECS -> o.specs() == null || o.specs().isEmpty() ? null : write(o.specs());
            case CARD_PHOTOS -> o.photos() == null ? null : String.join("\n", o.photos());
            default -> null;                // the price is never the business of the AI
        };
        return v == null ? "" : v.strip();
    }

    private String write(Map<String, Object> specs) {
        try {
            return mapper.writeValueAsString(new java.util.TreeMap<>(specs));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String plain(String title) {
        return title.strip().toLowerCase(Locale.ROOT);
    }
}
