package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopCard;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Candidate;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Match;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.ShopItem;
import com.maxsolch.shop.procurement.domain.evidence.Dictionary;
import com.maxsolch.shop.procurement.domain.evidence.ParsedVariant;
import com.maxsolch.shop.procurement.domain.evidence.VariantParser;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** The executions of the shop in the words of the comparison, with the one dictionary everything is compared by. */
@Component
class SupplyOffers {

    private final Dictionary dictionary = read();
    private final VariantParser parser = new VariantParser(dictionary);
    private final CatalogMatcher matcher = new CatalogMatcher(dictionary);

    Dictionary dictionary() {
        return dictionary;
    }

    /** Archived cards too: what the shop no longer shows is still not a new product. */
    List<ShopItem> of(List<ShopCard> cards) {
        List<ShopItem> out = new ArrayList<>();
        for (ShopCard c : cards) {
            if (c.variants().isEmpty()) {
                out.add(new ShopItem(c.id(), null, parser.offer(c.title(), null), c.archived()));
            }
            c.variants().forEach(v -> out.add(new ShopItem(c.id(), v.id(), parser.offer(c.title(), v.name()), c.archived())));
        }
        return out;
    }

    /** What the shop has for these words. */
    Match match(String title, String variant, List<ShopCard> cards) {
        return matcher.match(parser.line(title, variant), of(cards));
    }

    ParsedVariant line(String title, String variant) {
        return parser.line(title, variant);
    }

    Set<String> differences(ParsedVariant line, ShopItem o) {
        return matcher.differences(line, o.facts());
    }

    Candidate compare(ParsedVariant line, ShopItem o) {
        return matcher.compare(line, o);
    }

    private static Dictionary read() {
        try (var in = new ClassPathResource("procurement/evidence/dictionary-1.txt").getInputStream()) {
            return Dictionary.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
