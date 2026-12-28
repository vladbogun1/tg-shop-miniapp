package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCards;
import com.maxsolch.shop.catalog.app.ProcurementCards.NewCard;
import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.LineBasis;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyNewCard;
import com.maxsolch.shop.procurement.domain.SupplyCards.Made;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Known;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CardGroup;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Member;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Makes the cards and the variants the checked supply adds to the shop and puts its lines on them. The choice becomes a word of a
 * person about the line, so a supply taken back to the check finds its cards instead of making them again.
 */
@Component
class SupplyNewCards {

    /** Several goods of one card and nothing in the order to tell this one by. */
    private static final String PLAIN = "Обычный";
    private static final String WHY = "карточка создана из этой строки";

    private final ProcurementCards cards;
    private final ProcurementCatalog catalog;
    private final SupplyCardValues values;
    private final SupplyJson json;

    SupplyNewCards(ProcurementCards cards, ProcurementCatalog catalog, SupplyCardValues values, SupplyJson json) {
        this.cards = cards;
        this.catalog = catalog;
        this.values = values;
        this.json = json;
    }

    /** The caller holds the lock of new cards and has just run the review. */
    SupplyDetails make(SupplyDetails d, List<SupplyLine> all, long adminId) {
        List<String> taken = values.of(d, all, catalog.all(), false).stream().filter(SupplyNewCard::sameTitle).map(SupplyNewCard::key).toList();
        if (!taken.isEmpty()) {
            throw new DomainException.Conflict(SupplyError.SAME_TITLE).withDetails(Map.of("cards", taken));
        }
        Map<String, SupplyLine> lines = all.stream().collect(Collectors.toMap(SupplyLine::getSourceKey, Function.identity(), (a, b) -> a));
        Map<String, Fact> said = new HashMap<>();
        Map<String, Made> made = new HashMap<>();
        for (CardGroup g : d.cards().groups()) {
            UUID product = g.productId() != null ? g.productId() : cards.create(card(g, d));
            if (g.productId() == null) {
                made.put(g.key(), Made.of(product, adminId));
            }
            boolean named = g.productId() != null || g.lines().stream().anyMatch(m -> m.variant() != null);
            for (Member m : g.lines()) {
                UUID variant = named ? cards.variant(product, m.variant() == null ? PLAIN : m.variant()) : null;
                put(lines.get(m.line()), product, variant, said);
            }
        }
        return d.with(said).cards(d.cards().made(made));
    }

    private NewCard card(CardGroup g, SupplyDetails d) {
        String price = values.value(SupplyEdit.CARD_PRICE, g, d);
        return new NewCard(values.value(SupplyEdit.CARD_TITLE, g, d), given(SupplyEdit.CARD_TEXT, g, d), given(SupplyEdit.CARD_BRAND, g, d),
                given(SupplyEdit.CARD_CATEGORY, g, d), price.isEmpty() ? 0 : new BigDecimal(price).movePointRight(2).longValueExact());
    }

    private String given(SupplyEdit e, CardGroup g, SupplyDetails d) {
        String v = values.value(e, g, d);
        return v.isEmpty() ? null : v;
    }

    private void put(SupplyLine l, UUID product, UUID variant, Map<String, Fact> said) {
        l.means(SupplyLine.Link.CHOSEN, product, variant);
        Map<Field, String> basis = json.read(l.getFacts(), LineBasis.class).basis();
        said.put(Facts.key(l.getSourceKey(), Field.PRODUCT), new Fact(Known.key(product, variant), basis.get(Field.PRODUCT)));
        said.put(Facts.key(l.getSourceKey(), Field.PRODUCT_REASON), new Fact(WHY, basis.get(Field.PRODUCT_REASON)));
    }
}
