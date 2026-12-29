package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.OcrPage.Abilities;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Block;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.Reading.ReadPage;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Unread;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.PageReadings;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Document;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Line;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Whatever the readers leave out, the review ends with questions and not with an exception: a supply whose review throws is «being
 * read» for ever. Money always belongs to the lines that are priced, in the same order.
 */
class BrokenReadingTest {

    private static final int SEEDS = 4000;
    private static final Dictionary DICTIONARY = dictionary();
    private static final Review REVIEW = new Review(DICTIONARY);
    private static final UUID CARD = new UUID(0, 1);
    private static final List<CatalogMatcher.ShopItem> SHOP = List.of(new CatalogMatcher.ShopItem(CARD, null,
            new VariantParser(DICTIONARY).offer("Мышь ATK A9 Plus чёрная", null), false));

    @Test
    void anyReadingEndsWithQuestionsAndMoneyAtItsOwnLines() {
        for (int seed = 0; seed < SEEDS; seed++) {
            Random r = new Random(seed);
            List<PageReadings> pages = new ArrayList<>();
            Map<String, Block> closer = new HashMap<>();
            for (int p = 0; p < 1 + r.nextInt(3); p++) {
                ReadPage a = page("p" + p, r);
                ReadPage b = r.nextInt(3) == 0 ? page("p" + p, r) : a;
                pages.add(new PageReadings("p" + p, r.nextInt(12) == 0 ? null : a, r.nextInt(12) == 0 ? null : b, null));
                if (r.nextBoolean()) {
                    closer.put("p" + p + "-a" + r.nextInt(4), block(r, r.nextInt(900)));
                }
            }
            Facts facts = Facts.NONE;
            for (int turn = 0; turn < 3; turn++) {
                ReviewResult result;
                try {
                    result = REVIEW.evaluate(new ReviewInput(pages, closer, List.of(), List.of(), facts, r.nextBoolean() ? Map.of("USD", new BigDecimal("45")) : Map.of(),
                            SHOP, Map.of(), Map.of("temu", 5L), Map.of(), Set.of(), Abilities.NONE, LocalDate.of(2026, 12, 30)));
                } catch (RuntimeException e) {
                    throw new AssertionError("seed " + seed + ", turn " + turn, e);
                }
                result.documents().forEach(BrokenReadingTest::moneyIsAtItsLines);
                facts = answered(result, facts, r);
            }
        }
    }

    private static void moneyIsAtItsLines(Document d) {
        assertThat(d.money().lines()).extracting(InvoiceMoney.LineMoney::grossMinor)
                .containsExactlyElementsOf(d.lines().stream().filter(Line::priced).map(Line::grossMinor).toList());
    }

    private static Facts answered(ReviewResult result, Facts facts, Random r) {
        Facts out = facts;
        for (Question q : result.questions()) {
            if (r.nextBoolean() && !q.choices().isEmpty()) {
                out = out.with(q.scope(), q.field(), q.choices().get(r.nextInt(q.choices().size())).value(), q.basis());
            }
        }
        for (Document d : result.documents()) {
            for (Line l : d.lines()) {
                if (r.nextInt(6) == 0) {
                    out = out.with(l.key(), Field.STATE, "SKIP", null);
                }
            }
        }
        return out;
    }

    private static ReadPage page(String id, Random r) {
        List<Block> blocks = new ArrayList<>();
        for (int i = 0; i < r.nextInt(8); i++) {
            blocks.add(block(r, i * 110));
        }
        List<Unread> unread = r.nextBoolean() ? List.of() : List.of(new Unread(box(r, 900), pick(r, null, "", "—", "x2", "MCHOSE A7V2"), pick(r, "CUT", "POSSIBLE_ITEM", "POSSIBLE_AMOUNT")));
        return new ReadPage(id, r.nextBoolean() ? null : Integer.valueOf(r.nextInt(5)), blocks, unread);
    }

    private static Block block(Random r, int top) {
        Kind kind = r.nextInt(2) == 0 ? Kind.ITEM : Kind.values()[r.nextInt(Kind.values().length)];
        boolean item = kind == Kind.ITEM;
        String title = item ? pick(r, null, "", "Бездротова ігрова миша ATK ...", "ATK A9 Plus", "Кабель C01 E") : kind == Kind.SELLER ? "TEMU" : null;
        return new Block(kind, kind == Kind.SELLER ? "TEMU" : pick(r, null, "", "3 товарів", "ATK A9 Plus"), box(r, top), title, null, item ? pick(r, null, "", "Чорний", "Білий A9 PLUS") : null, null, null,
                item ? pick(r, null, "", "x1", "x2", "?") : null, null, item ? pick(r, null, "10,00$", "20,00$", "—") : null, item ? pick(r, null, null, "20,00$") : null,
                item ? null : pick(r, null, "3,00$", "10,00$", "20,00$", "PO-1"), pick(r, null, "USD"), pick(r, null, "item", "order", "cart"), pick(r, null, true, false),
                r.nextInt(6) == 0, r.nextInt(6) == 0);
    }

    private static Box box(Random r, int top) {
        return r.nextInt(6) == 0 ? null : new Box(30, top, 970, top + 40 + r.nextInt(60));
    }

    @SafeVarargs
    private static <V> V pick(Random r, V... of) {
        return of[r.nextInt(of.length)];
    }

    private static Dictionary dictionary() {
        try (InputStream in = Dictionary.class.getResourceAsStream("/procurement/evidence/dictionary-1.txt")) {
            return Dictionary.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
