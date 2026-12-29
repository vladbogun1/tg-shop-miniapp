package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.ShopItem;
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
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Two orders of one marketplace on two pictures, in the way the model reads such pictures (the sums are invented): no order number, shortened names,
 * the old price and the price that was paid in one line. A person must not be asked a single question about money here.
 */
class MarketplaceOrderTest {

    private static final Dictionary DICTIONARY = dictionary();
    private static final Review REVIEW = new Review(DICTIONARY);
    private static final VariantParser PARSER = new VariantParser(DICTIONARY);
    private static final UUID BLACK = new UUID(0, 1);
    private static final UUID WHITE = new UUID(0, 2);
    private static final List<ShopItem> SHOP = List.of(new ShopItem(BLACK, null, PARSER.offer("Мышь ATK A9 Plus чёрная", null), false),
            new ShopItem(WHITE, null, PARSER.offer("Мышь ATK A9 Plus белая", null), false));

    private static final String MOUSE = "Бездротова ігрова миша ATK ...";
    private final Map<String, Block> closer = new HashMap<>();
    private Facts facts = Facts.NONE;

    @Test
    void twoOrdersWithTwoPricesInALineNeedNoAnswerAboutMoney() {
        ReviewResult r = review(first(Kind.DISCOUNT), second(Kind.DISCOUNT));

        assertThat(r.documents()).hasSize(2);
        assertThat(r.documents()).extracting(d -> d.money().total()).containsOnly(InvoiceMoney.Total.EXACT);
        assertThat(lines(r, 0)).extracting(Line::unitMinor).containsExactly(1810L, 5040L);
        assertThat(lines(r, 0)).extracting(Line::qty).containsExactly(1, 2);
        assertThat(lines(r, 1)).extracting(Line::unitMinor).containsExactly(1960L, 1890L);
        assertThat(lines(r, 1)).extracting(Line::qty).containsExactly(2, 3);
        assertThat(r.documents().stream().mapToLong(d -> d.lines().stream().mapToLong(Line::grossMinor).sum())).containsExactly(11890L, 9590L);
        assertThat(r.questions()).extracting(Question::field).doesNotContain(Field.TOTAL, Field.BELONGS, Field.UNIT, Field.QTY, Field.HOLE);
    }

    @Test
    void aNameCutBeforeItsModelIsNotCalledAbsentFromTheShop() {
        String key = lines(review(first(Kind.DISCOUNT)), 0).getLast().key();
        assertThat(review(first(Kind.DISCOUNT)).questions()).filteredOn(q -> q.field() == Field.PRODUCT && key.equals(q.scope())).singleElement()
                .satisfies(q -> assertThat(q.reason()).contains("обрезано").doesNotContain("магазине нет"));
    }

    @Test
    void theOldPriceMayBeNamedAsItIs() {
        ReviewResult r = review(first(Kind.STRUCK_PRICE), second(Kind.UNKNOWN));
        assertThat(r.documents()).extracting(d -> d.money().total()).containsOnly(InvoiceMoney.Total.EXACT);
        assertThat(r.questions()).extracting(Question::field).doesNotContain(Field.TOTAL, Field.BELONGS, Field.UNIT, Field.HOLE);
    }

    @Test
    void aCloserLookAtACutTotalSpoilsNothing() {
        closer.put("p60-a7", new Block(Kind.TOTAL, "110,90$", new Box(0, 900, 1000, 1000), null, null, null, null, null, null, null, null, null, "110,90$", "USD",
                null, null, false, true));
        assertThat(review(first(Kind.DISCOUNT), second(Kind.DISCOUNT)).documents()).extracting(d -> d.money().total()).containsOnly(InvoiceMoney.Total.EXACT);
    }

    @Test
    void aPriceThatDoesNotMeetTheTotalIsNotTakenSilently() {
        ReadPage p = new ReadPage("p60", 1, List.of(item(MOUSE, "Чорний A9 PLUS", "x2", "22,50$", 200), inner(Kind.DISCOUNT, "18,10$", 260), sum(Kind.TOTAL, "40,00$", 700)), List.of());
        ReviewResult r = review(p);
        assertThat(r.documents().getFirst().money().total()).isNotEqualTo(InvoiceMoney.Total.EXACT);
        assertThat(r.questions()).isNotEmpty();
    }

    @Test
    void picturesThatDoNotAddUpApartStayOneOrder() {
        ReadPage one = new ReadPage("p60", 1, List.of(item(MOUSE, "Чорний A9 PLUS", "x1", "10,00$", 200), sum(Kind.TOTAL, "30,00$", 700)), List.of());
        ReadPage two = new ReadPage("p61", 1, List.of(item(MOUSE, "Білий A9 PLUS", "x1", "25,00$", 200), sum(Kind.TOTAL, "35,00$", 700)), List.of());
        assertThat(review(one, two).documents()).hasSize(1);
    }

    @Test
    void theOnlySumUnderTheGoodsIsTheTotalWhateverItIsCalled() {
        ReadPage one = named(first(Kind.STRUCK_PRICE), Kind.SUBTOTAL);
        ReviewResult both = review(one, named(second(Kind.STRUCK_PRICE), Kind.SUBTOTAL));
        ReviewResult differ = reviewed(List.of(new PageReadings("p60", first(Kind.STRUCK_PRICE), one, null),
                new PageReadings("p61", second(Kind.STRUCK_PRICE), second(Kind.STRUCK_PRICE), null)));
        for (ReviewResult r : List.of(both, differ)) {
            assertThat(r.documents()).extracting(Document::totalMinor).containsExactly(11890L, 9590L);
            assertThat(r.questions()).extracting(Question::field).doesNotContain(Field.TOTAL, Field.BELONGS, Field.HOLE);
        }
    }

    @Test
    void aSumBeforeDiscountsOrOneThatDoesNotMeetTheGoodsIsNotTheTotal() {
        Block goods = item(MOUSE, "Чорний A9 PLUS", "x1", "20,00$", 200);
        ReadPage before = new ReadPage("p60", 1, List.of(goods, new Block(Kind.SUBTOTAL, "商品总价 20,00$", new Box(600, 700, 970, 740), null, null, null, null,
                null, null, null, null, null, "20,00$", "USD", "order", null, false, false)), List.of());
        ReadPage other = new ReadPage("p60", 1, List.of(goods, sum(Kind.SUBTOTAL, "21,00$", 700)), List.of());
        ReadPage coupon = new ReadPage("p60", 1, List.of(goods, sum(Kind.SUBTOTAL, "20,00$", 700), sum(Kind.COUPON, "5,00$", 800)), List.of());
        for (ReadPage p : List.of(before, other, coupon)) {
            assertThat(review(p).questions()).extracting(Question::field).containsAnyOf(Field.TOTAL, Field.BELONGS);
        }
    }

    @Test
    void theSameWordsAreAnsweredOnce() {
        ReviewResult r = review(first(Kind.DISCOUNT), second(Kind.DISCOUNT));
        Line black = lines(r, 0).getFirst();
        facts = facts.with(black.key(), Field.PRODUCT, BLACK.toString(), black.basis().get(Field.PRODUCT));
        r = review(first(Kind.DISCOUNT), second(Kind.DISCOUNT));
        assertThat(lines(r, 1).getLast().product().productId()).isEqualTo(BLACK);
        assertThat(lines(r, 1).getFirst().product()).as("another variant is another card").isNotEqualTo(lines(r, 1).getLast().product());
    }

    @Test
    void aDiscountIsAskedAboutWhenItsPlaceAndItsNameDisagree() {
        Block coupon = new Block(Kind.COUPON, "-10,00$", new Box(600, 530, 900, 560), null, null, null, null, null, null, null, null, null, "10,00$", "USD", "order", null, false, false);
        assertThat(discounted(coupon, "40,00$").questions()).extracting(Question::field).contains(Field.BELONGS);
        ReadPage one = new ReadPage("p60", 2, List.of(item(MOUSE, "Чорний A9 PLUS", "x1", "20,00$", 200), inner(Kind.DISCOUNT, "8,00$", 260),
                item(MOUSE, "Білий A9 PLUS", "x1", "30,00$", 400), sum(Kind.TOTAL, "42,00$", 700)), List.of());
        List<Block> other = new ArrayList<>(one.blocks());
        other.set(1, sum(Kind.DISCOUNT, "8,00$", 260));
        ReviewResult r = reviewed(List.of(new PageReadings("p60", one, new ReadPage("p60", 2, other, List.of()), null)));
        assertThat(r.questions()).extracting(Question::field).contains(Field.BELONGS);
    }

    @Test
    void aDiscountOfALineThatIsNotSeenIsAskedAboutAtACentOfRoundingToo() {
        assertThat(discounted(inner(Kind.DISCOUNT, "3,00$", 600), "46,99$").questions()).extracting(Question::field).contains(Field.BELONGS);
    }

    @Test
    void aSmallSumInsideALineIsNotHiddenByTheOnlySum() {
        for (Block b : List.of(inner(Kind.FREIGHT, "3,00$", 260), inner(Kind.UNKNOWN, "3,00$", 260), inner(Kind.DISCOUNT, "3,00$", 260), inner(Kind.DISCOUNT, "16,00$", 260))) {
            ReadPage p = new ReadPage("p60", 1, List.of(item(MOUSE, "Чорний A9 PLUS", "x3", "10,00$", 200), b, sum(Kind.SUBTOTAL, "30,00$", 700)), List.of());
            assertThat(review(p).documents().getFirst().totalMinor()).isNull();
        }
    }

    @Test
    void goodsAPersonCalledTheSameAreNotBoughtTwice() {
        Block goods = item(MOUSE, "Чорний A9 PLUS", "x1", "30,00$", 200);
        ReadPage one = new ReadPage("p60", 1, List.of(goods, sum(Kind.TOTAL, "30,00$", 700)), List.of());
        for (List<Block> below : List.of(List.of(goods), List.of(goods, sum(Kind.SUBTOTAL, "30,00$", 700)))) {
            facts = Facts.NONE;
            ReadPage two = new ReadPage("p61", 1, below, List.of());
            Question repeat = review(one, two).questions().stream().filter(q -> q.field() == Field.REPEAT).findFirst().orElseThrow();
            facts = facts.with(repeat.scope(), Field.REPEAT, "ONE", repeat.basis());
            assertThat(review(one, two).documents()).singleElement().satisfies(d -> assertThat(d.lines()).hasSize(1));
        }
    }

    @Test
    void aRepeatInOneOrderDoesNotGlueTheNextOneToIt() {
        Block b = item(MOUSE, "Білий A9 PLUS", "x1", "20,00$", 800);
        ReadPage one = new ReadPage("p60", 2, List.of(item(MOUSE, "Чорний A9 PLUS", "x1", "30,00$", 200), sum(Kind.TOTAL, "30,00$", 500), b), List.of());
        ReadPage two = new ReadPage("p61", 1, List.of(b, sum(Kind.TOTAL, "20,00$", 960)), List.of());
        Question repeat = review(one, two).questions().stream().filter(q -> q.field() == Field.REPEAT).findFirst().orElseThrow();
        facts = facts.with(repeat.scope(), Field.REPEAT, "ONE", repeat.basis());
        assertThat(review(one, two).documents()).extracting(Document::totalMinor).containsExactly(3000L, 2000L);
    }

    @Test
    void anAdvertUnderAFinishedOrderIsNotAskedAbout() {
        Unread advert = new Unread(new Box(0, 820, 499, 1000), "MCHOSE A7V2 PRO", "POSSIBLE_ITEM");
        Unread cart = new Unread(new Box(930, 700, 976, 730), "2", "POSSIBLE_QUANTITY");
        for (String pieces : List.of("3 товарів", "4 товари")) {
            List<Block> blocks = new ArrayList<>(first(Kind.STRUCK_PRICE).blocks());
            blocks.set(1, count(pieces, 90));
            blocks.set(blocks.size() - 1, sum(Kind.TOTAL, "118,90$", 760));
            assertThat(review(new ReadPage("p60", 2, blocks, List.of(advert, cart))).questions().stream().filter(q -> q.field() == Field.HOLE)).hasSize(pieces.startsWith("4") ? 2 : 0);
        }
    }

    @Test
    void aNumberNextToGoodsIsAlwaysAskedAbout() {
        List<Block> blocks = new ArrayList<>(first(Kind.STRUCK_PRICE).blocks());
        blocks.set(1, count("3 товарів", 90));
        blocks.set(blocks.size() - 1, sum(Kind.TOTAL, "118,90$", 960));
        int last = blocks.stream().filter(b -> b.kind() == Kind.ITEM).mapToInt(b -> b.box().bottom()).max().orElseThrow();
        for (int gap : List.of(-20, 40, 120)) {
            Unread number = new Unread(new Box(930, last + gap, 976, last + gap + 24), "x3", "POSSIBLE_QUANTITY");
            assertThat(review(new ReadPage("p60", 2, blocks, List.of(number))).questions().stream().anyMatch(q -> q.field() == Field.HOLE))
                    .isEqualTo(gap < 100);
        }
    }

    @Test
    void anUnreadPlaceOfTheNextOrderIsNoAdvert() {
        Unread place = new Unread(new Box(30, 900, 970, 990), "Мишка", "POSSIBLE_ITEM");
        List<Block> order = List.of(item(MOUSE, "Чорний A9 PLUS", "x1", "10,00$", 200), new Block(Kind.TOTAL, "Сума 1 товару: 10,00$", new Box(30, 400, 970, 440),
                null, null, null, null, null, null, null, null, null, "10,00$", "USD", "order", null, false, false));
        assertThat(review(new ReadPage("p60", null, order, List.of(place))).questions()).extracting(Question::field).doesNotContain(Field.HOLE);
        for (Block next : List.of(number("PO-2", 500), head("TEMU", 500), count("2 товари", 500), item(MOUSE, "Білий A9 PLUS", "x1", "20,00$", 600))) {
            List<Block> blocks = new ArrayList<>(order);
            blocks.add(next);
            assertThat(review(new ReadPage("p60", null, blocks, List.of(place))).questions()).extracting(Question::field).contains(Field.HOLE);
        }
    }

    @Test
    void aNoticeWithANameOfGoodsIsOneQuestionAndNoLine() {
        Block notice = new Block(Kind.ITEM, "Бездротова ігрова миша ...", new Box(47, 118, 445, 131), "Бездротова ігрова миша ...", null, null, null, null, null, null, null,
                null, null, null, null, null, false, false);
        List<Block> seen = new ArrayList<>(second(Kind.STRUCK_PRICE).blocks());
        seen.add(1, notice);
        ReadPage one = first(Kind.STRUCK_PRICE);
        ReadPage two = second(Kind.STRUCK_PRICE);
        ReviewResult r = reviewed(List.of(new PageReadings("p60", one, one, null), new PageReadings("p61", two, new ReadPage("p61", 3, seen, List.of()), null)));
        assertThat(r.documents()).extracting(Document::totalMinor).containsExactly(11890L, 9590L);
        assertThat(r.documents()).extracting(d -> d.lines().size()).containsExactly(2, 2);
        assertThat(r.questions()).filteredOn(q -> q.field() == Field.HOLE).hasSize(1);
        assertThat(r.questions()).extracting(Question::field).doesNotContain(Field.QTY, Field.UNIT, Field.TOTAL);
        Question hole = r.questions().stream().filter(q -> q.field() == Field.HOLE).findFirst().orElseThrow();
        facts = facts.with(hole.scope(), Field.HOLE, "ITEM", hole.basis());
        ReviewResult more = reviewed(List.of(new PageReadings("p60", one, one, null), new PageReadings("p61", two, new ReadPage("p61", 3, seen, List.of()), null)));
        assertThat(more.documents()).extracting(d -> d.lines().size()).containsExactly(2, 3);
        assertThat(lines(more, 1).getLast().title()).startsWith("Бездротова");
        assertThat(more.questions()).extracting(Question::field).contains(Field.QTY, Field.UNIT).doesNotContain(Field.HOLE);
    }

    @Test
    void oneOptionSpelledInTwoLikeLanguagesIsNotAskedAbout() {
        for (List<String> way : List.of(List.of("Білый", "Білий"), List.of("Черний", "Чорний"))) {
            ReadPage a = new ReadPage("p60", 1, List.of(item(MOUSE, way.getFirst(), "x1", "10,00$", 200)), List.of());
            ReadPage b = new ReadPage("p60", 1, List.of(item(MOUSE, way.getLast(), "x1", "10,00$", 200)), List.of());
            ReviewResult r = reviewed(List.of(new PageReadings("p60", a, b, null)));
            assertThat(r.questions()).extracting(Question::field).doesNotContain(Field.MARKING, Field.COLOR);
            assertThat(lines(r, 0).getFirst().facts().features()).containsKey(Feature.COLOR);
        }
    }

    @Test
    void wordsReadTogetherDoNotHideWhatWasReadApart() {
        ReadPage a = new ReadPage("p60", 1, List.of(item(MOUSE, "Shadow White", "x1", "10,00$", 200)), List.of());
        ReadPage b = new ReadPage("p60", 1, List.of(item(MOUSE, "ShadowWhite", "x1", "10,00$", 200)), List.of());
        ParsedVariant alone = lines(review(a), 0).getFirst().facts();
        assertThat(lines(reviewed(List.of(new PageReadings("p60", a, b, null))), 0).getFirst().facts()).isEqualTo(alone);
    }

    @Test
    void anEmptyEdgeOfAPictureIsNoRepeatOfTheGoodsAbove() {
        Block edge = new Block(Kind.ITEM, "PDF Посібник", new Box(70, 0, 967, 43), null, null, null, null, null, null, null, null, null, null, null, "item", null, true, false);
        ReadPage one = first(Kind.STRUCK_PRICE);
        ReadPage two = new ReadPage("p61", 1, List.of(item("Ігрова механічна клавіатура A…", "Озеро Зелене", "x1", "44,10$", 200)), List.of());
        List<Block> seen = new ArrayList<>(two.blocks());
        seen.addFirst(edge);
        ReviewResult r = reviewed(List.of(new PageReadings("p60", one, one, null), new PageReadings("p61", two, new ReadPage("p61", 2, seen, List.of()), null)));
        assertThat(r.documents()).extracting(d -> d.lines().size()).containsExactly(2, 1);
        assertThat(r.documents().getFirst().totalMinor()).isEqualTo(11890L);
        assertThat(r.questions()).extracting(Question::field).contains(Field.HOLE).doesNotContain(Field.REPEAT, Field.QTY, Field.UNIT);
    }

    @Test
    void oneMoreGoodsInAnUnreadPlaceIsALineToFillIn() {
        ReadPage p = new ReadPage("p60", null, List.of(item(MOUSE, "Чорний A9 PLUS", "x1", "10,00$", 200)), List.of(new Unread(new Box(30, 500, 970, 600), null, "POSSIBLE_ITEM")));
        Question hole = review(p).questions().stream().filter(q -> q.field() == Field.HOLE).findFirst().orElseThrow();
        facts = facts.with(hole.scope(), Field.HOLE, "ITEM", hole.basis());
        Line more = lines(review(p), 0).getLast();
        assertThat(lines(review(p), 0)).hasSize(2);
        assertThat(review(p).questions()).filteredOn(q -> more.key().equals(q.scope())).extracting(Question::field).contains(Field.QTY, Field.UNIT, Field.MODEL);
    }

    @Test
    void aLineWithoutAQuantityIsAskedAbout() {
        Block line = new Block(Kind.ITEM, MOUSE, new Box(30, 200, 970, 350), MOUSE, null, "Чорний A9 PLUS", null, null, null, null, null, "10,00$", null, "USD", "item", null, false, false);
        ReadPage p = new ReadPage("p60", 2, List.of(line, item(MOUSE, "Білий A9 PLUS", "x1", "20,00$", 400), sum(Kind.TOTAL, "20,00$", 700)), List.of());
        ReviewResult r = review(p);
        assertThat(r.questions()).extracting(Question::field).contains(Field.QTY);
        assertThat(lines(r, 0)).extracting(Line::priced).containsExactly(false, true);
        assertThat(r.documents().getFirst().money().lines()).extracting(InvoiceMoney.LineMoney::grossMinor).containsExactly(2000L);
        facts = facts.with(lines(r, 0).getFirst().key(), Field.STATE, "SKIP", null);
        assertThat(lines(review(p), 0)).hasSize(2);
    }

    @Test
    void aNameThatTookInTheVariantAndALookAtTheNeighbourSpoilNothing() {
        List<Block> a = List.of(item("2 набори (40 шт.) PTFE мале...", "чорний", "x1", "1,50$", 400), item("Кабель ATTACK SHARK C01 ULT... E", null, "x1", "4,50$", 600), sum(Kind.TOTAL, "6,00$", 900));
        List<Block> b = List.of(a.get(0), item("Кабель ATTACK SHARK C01 ULT…", "E", "x1", "4,50$", 600), a.get(2));
        closer.put("p60-a1", a.getFirst());
        ReviewResult r = reviewed(List.of(new PageReadings("p60", new ReadPage("p60", 2, a, List.of()), new ReadPage("p60", 2, b, List.of()), null)));
        assertThat(lines(r, 0)).extracting(Line::grossMinor).containsExactly(150L, 450L);
        assertThat(r.documents().getFirst().totalMinor()).isEqualTo(600L);
    }

    @Test
    void aPictureNothingWasReadOnIsAskedAbout() {
        ReadPage empty = new ReadPage("p61", 1, List.of(), List.of(new Unread(new Box(0, 0, 1000, 500), "?", "POSSIBLE_ITEM")));
        assertThat(review(first(Kind.STRUCK_PRICE), empty).questions()).extracting(Question::field).contains(Field.HOLE);
    }

    @Test
    void goodsOfAnOrderWithoutItsHeadDoNotStickToTheOneBefore() {
        ReadPage headless = new ReadPage("p61", 1, List.of(item(MOUSE, "Рожевий A9 PLUS", "x1", "20,40$", 200)), List.of());
        ReadPage third = new ReadPage("p62", 1, List.of(number("PO-1", 40), item(MOUSE, "Зелений A9 PLUS", "x1", "6,00$", 200), sum(Kind.TOTAL, "5,10$", 700)), List.of());
        ReadPage fourth = new ReadPage("p63", 1, List.of(number("PO-2", 40), item(MOUSE, "Синій A9 PLUS", "x1", "28,60$", 200), sum(Kind.SUBTOTAL, "28,60$", 700)), List.of());
        ReviewResult r = review(named(first(Kind.STRUCK_PRICE), Kind.SUBTOTAL), headless, third, fourth);
        assertThat(r.documents()).extracting(Document::totalMinor).containsExactly(11890L, null, 510L, 2860L);
        assertThat(r.documents()).extracting(d -> d.lines().size()).containsExactly(2, 1, 1, 1);
        assertThat(r.documents()).extracting(Document::orderNo).containsExactly(null, null, "PO-1", "PO-2");
        assertThat(r.questions().stream().filter(q -> q.field() == Field.TOTAL)).extracting(Question::scope)
                .containsExactlyInAnyOrder(r.documents().get(1).key(), r.documents().get(2).key());
    }

    @Test
    void aSingleLetterLeftOfACutWordIsNotAModel() {
        String name = "Ігрова механічна клавіатура ";
        assertThat(Printed.codes(name + "A...")).isEqualTo(Printed.codes(name + "А…")).isEmpty();
        assertThat(Printed.codes("Мышь ATK A9 ...")).containsExactlyInAnyOrder("atk", "a", "9");
    }

    @Test
    void theSameCutWordsAtAnotherPriceAreAskedAbout() {
        ReadPage p = new ReadPage("p60", 2, List.of(item(MOUSE, "A9 PLUS", "x1", "20,00$", 200), item(MOUSE, "A9 PLUS", "x1", "55,00$", 400),
                sum(Kind.TOTAL, "75,00$", 700)), List.of());
        Line one = lines(review(p), 0).getFirst();
        facts = facts.with(one.key(), Field.PRODUCT, BLACK.toString(), one.basis().get(Field.PRODUCT));
        assertThat(lines(review(p), 0).getLast().product()).isNull();
    }

    @Test
    void aDiscountPrintedAtALineMakesOnlyThatLineCheaper() {
        assertThat(paid(inner(Kind.DISCOUNT, "10,00$", 260), "40,00$")).containsExactly(1000L, 3000L);
        assertThat(paid(inner(Kind.DISCOUNT, "3,00$", 260), "47,00$")).containsExactly(1700L, 3000L);
    }

    @Test
    void aDiscountOfALineThatIsNotSeenIsAskedAbout() {
        assertThat(discounted(inner(Kind.DISCOUNT, "3,00$", 600), "47,00$").questions()).extracting(Question::field).contains(Field.BELONGS);
    }

    @Test
    void deliveryOnTheNextPictureIsNotLost() {
        ReadPage goods = new ReadPage("p60", 1, List.of(item(MOUSE, "Чорний A9 PLUS", "x1", "30,00$", 200), sum(Kind.SUBTOTAL, "30,00$", 700)), List.of());
        ReadPage delivery = new ReadPage("p61", 0, List.of(sum(Kind.FREIGHT, "3,00$", 100)), List.of());
        assertThat(review(goods, delivery).questions()).extracting(Question::field).containsAnyOf(Field.TOTAL, Field.BELONGS);
    }

    @Test
    void anUnreadPlaceIsAHoleEvenWhenItsWordsAreSeenElsewhere() {
        for (String raw : List.of(MOUSE, "x2", "2")) {
            ReadPage p = new ReadPage("p60", 1, List.of(item(MOUSE, "Чорний A9 PLUS", "x2", "22,50$", 200)), List.of(new Unread(new Box(30, 900, 970, 960), raw, "POSSIBLE_ITEM")));
            assertThat(review(p).questions()).extracting(Question::field).contains(Field.HOLE);
        }
    }

    @Test
    void aPriceDrawnOnThePhotoIsNotAskedAboutWhenTheOrderAddsUp() {
        Block goods = item(MOUSE, "Чорний A9 PLUS", "x1", "319,60$", 200);
        assertThat(review(new ReadPage("p60", 1, List.of(goods, inner(Kind.UNKNOWN, "319,20$", 260), sum(Kind.TOTAL, "319,60$", 700)), List.of())).questions())
                .extracting(Question::field).doesNotContain(Field.HOLE, Field.TOTAL);
        assertThat(review(new ReadPage("p60", 1, List.of(goods, inner(Kind.UNKNOWN, "319,20$", 260), sum(Kind.TOTAL, "350,00$", 700)), List.of())).questions())
                .extracting(Question::field).contains(Field.HOLE);
    }

    @Test
    void twoOrdersStayTwoWhenAPersonCorrectsOneOfThem() {
        Line last = lines(review(first(Kind.STRUCK_PRICE), second(Kind.STRUCK_PRICE)), 1).getLast();
        facts = facts.with(last.key(), Field.QTY, "2", last.basis().get(Field.QTY));
        assertThat(review(first(Kind.STRUCK_PRICE), second(Kind.STRUCK_PRICE)).documents()).hasSize(2);
        facts = Facts.NONE.with(last.key(), Field.STATE, "SKIP", null);
        assertThat(review(first(Kind.STRUCK_PRICE), second(Kind.STRUCK_PRICE)).documents()).hasSize(2);
    }

    private ReviewResult discounted(Block discount, String total) {
        return review(new ReadPage("p60", 2, List.of(item(MOUSE, "Чорний A9 PLUS", "x1", "20,00$", 200), discount, item(MOUSE, "Білий A9 PLUS", "x1", "30,00$", 400),
                sum(Kind.TOTAL, total, 700)), List.of()));
    }

    /** What every line cost after the discounts. */
    private List<Long> paid(Block discount, String total) {
        ReviewResult r = discounted(discount, total);
        assertThat(r.questions()).extracting(Question::field).doesNotContain(Field.TOTAL, Field.BELONGS);
        return r.documents().getFirst().money().lines().stream().map(InvoiceMoney.LineMoney::netMinor).toList();
    }

    @Test
    void answersTellLinesWithTheSameNameApart() {
        ReadPage p = new ReadPage("p60", 2, List.of(item(MOUSE, "Чорний A9 PLUS", "x1", "20,00$", 200), item(MOUSE, "Білий A9 PLUS", "x2", "30,00$", 400),
                sum(Kind.DISCOUNT, "25,00$", 600)), List.of());
        List<String> labels = review(p).questions().stream().filter(q -> q.field() == Field.BELONGS).flatMap(q -> q.choices().stream()).map(Question.Choice::label).toList();
        assertThat(labels).doesNotHaveDuplicates();
        assertThat(labels).filteredOn(l -> l.contains("Білий")).singleElement().asString().contains("2 шт.").contains("30");
        assertThat(labels).as("a discount bigger than the line is not of that line").noneMatch(l -> l.contains("Чорний"));
    }

    private static ReadPage first(Kind price) {
        return new ReadPage("p60", 2, List.of(head("TEMU", 40), count("3", 90), item(MOUSE, "Чорний A9 PLUS", "x1", "22,50$", 200), inner(price, "18,10$", 260),
                item("Миша з електромагнітнім мік...", "[білий]", "x2", "62,00$", 400), inner(price, "50,40$", 460), coupon(), sum(Kind.TOTAL, "118,90$", 800)), List.of(new Unread(new Box(300, 200, 900, 230), MOUSE, "CUT"), new Unread(new Box(300, 400, 900, 430), "Миша з електромагнітнім мік...", "CUT")));
    }

    private static ReadPage second(Kind price) {
        return new ReadPage("p61", 2, List.of(head("TEMU", 40), count("5", 90), item(MOUSE, "Білий A9 PLUS", "x2", "23,50$", 200), inner(price, "19,60$", 260),
                item(MOUSE, "Чорний A9 PLUS", "x3", "22,50$", 400), inner(price, "18,90$", 460), sum(Kind.TOTAL, "95,90$", 800)), List.of());
    }

    private static Block head(String name, int top) {
        return new Block(Kind.SELLER, name, new Box(30, top, 400, top + 30), name, name, null, null, null, null, null, null, null, null, null, null, null, false, false);
    }

    private static Block number(String no, int top) {
        return new Block(Kind.ORDER_NO, no, new Box(30, top, 400, top + 30), null, null, null, null, null, null, null, null, null, no, null, "order", null, false, false);
    }

    private static Block count(String n, int top) {
        return new Block(Kind.ITEM_COUNT, n, new Box(30, top, 400, top + 30), null, null, null, null, null, n, null, null, null, null, null, null, null, false, false);
    }

    private static Block item(String title, String variant, String qty, String unit, int top) {
        return new Block(Kind.ITEM, title + " " + variant, new Box(30, top, 970, top + 150), title, null, variant, null, null, qty, null, unit, null, null, "USD", "item",
                true, false, false);
    }

    private static Block inner(Kind kind, String amount, int top) {
        return new Block(kind, amount, new Box(600, top, 900, top + 30), null, null, null, null, null, null, null, null, null, amount, "USD", "item", true, false, false);
    }

    private static Block coupon() {
        return new Block(Kind.COUPON, "застосовано", new Box(30, 700, 900, 730), null, null, null, null, null, null, null, null, null, null, null, "order", true, false, false);
    }

    private static Block sum(Kind kind, String amount, int top) {
        return new Block(kind, amount, new Box(600, top, 970, top + 40), null, null, null, null, null, null, null, null, null, amount, "USD", "order", null, false, false);
    }

    /** The same picture whose total the reader called something else. */
    private static ReadPage named(ReadPage p, Kind kind) {
        List<Block> blocks = p.blocks().stream().map(b -> b.kind() == Kind.TOTAL ? sum(kind, b.amount(), b.box().top()) : b).toList();
        return new ReadPage(p.pageId(), p.visibleItems(), blocks, p.unread());
    }

    private ReviewResult review(ReadPage... pages) {
        return reviewed(java.util.Arrays.stream(pages).map(p -> new PageReadings(p.pageId(), p, p, null)).toList());
    }

    private ReviewResult reviewed(List<PageReadings> all) {
        return REVIEW.evaluate(new ReviewInput(all, closer, List.of(), List.of(), facts, Map.of("USD", new BigDecimal("45")), SHOP, Map.of(), Map.of("temu", 5L),
                Map.of(), Set.of(), Abilities.NONE, LocalDate.of(2026, 12, 30)));
    }

    private static List<Line> lines(ReviewResult r, int document) {
        Document d = r.documents().get(document);
        return d.lines();
    }

    private static Dictionary dictionary() {
        try (InputStream in = Dictionary.class.getResourceAsStream("/procurement/evidence/dictionary-1.txt")) {
            return Dictionary.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
