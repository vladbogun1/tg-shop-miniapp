package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.OcrPage.Abilities;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Block;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.Reading.ReadPage;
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
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Two readers of one picture tell it differently, in the ways seen on real pictures; the goods and the sums are invented. */
class ReadingDifferencesTest {

    private static final Review REVIEW = new Review(dictionary());

    @Test
    void thePriceAfterThePromotionIsThePriceOfTheGoods() {
        ReadPage a = page(item("Миша A9", "Чорний", "x2", "30,00$", 200), note("Після застосування акцій: 24,00$", "24,00$", 300), total("48,00$"));
        ReadPage b = page(item("Миша A9", "Чорний", "x2", "24,00$", 200), sum(Kind.STRUCK_PRICE, "30,00$", 210), total("48,00$"));
        assertThat(lines(a, b)).singleElement().extracting(Line::qty, Line::unitMinor).containsExactly(2, 2400L);
        // a small picture: the first word and the sign are misread
        ReadPage small = page(item("Миша A9", "Чорний", "x2", "30,00S", 200), block(Kind.UNKNOWN, "Псина застосування акцій: 24.00S", "24.00S", null, 300), total("48,00$"));
        assertThat(lines(small, b)).singleElement().extracting(Line::unitMinor).isEqualTo(2400L);
    }

    @Test
    void theOldPriceOfOneReaderIsNotAskedAboutAgainstThePriceOfTheOther() {
        ReadPage a = page(item("Кабель USB", "Чорний", "x1", "7,10$", 200));
        ReadPage b = page(item("Кабель USB", "Чорний", "x1", "4,50$", 200), sum(Kind.STRUCK_PRICE, "7,10$", 210));
        assertThat(lines(a, b)).singleElement().extracting(Line::unitMinor).isEqualTo(450L);
        // nobody calls the higher one old: they really disagree
        ReadPage odd = page(item("Кабель USB", "Чорний", "x1", "7,10$", 200));
        ReadPage low = page(item("Кабель USB", "Чорний", "x1", "4,50$", 200));
        assertThat(lines(low, odd)).singleElement().extracting(Line::unitMinor).isNull();
    }

    @Test
    void theSameGoodsSeenInOtherPlacesAreOneLine() {
        ReadPage a = page(item("Миша A9", "Чорний", "x2", "20,00$", 100), item("Килимок Zero", "Синій", "x1", "10,00$", 300), total("50,00$"));
        ReadPage b = page(item("Миша A9", "Чорний", "x2", "20,00$", 260), item("Килимок Zero", "Синій", "x1", "10,00$", 480), total("50,00$"));
        assertThat(lines(a, b)).extracting(Line::qty).containsExactly(2, 1);
    }

    @Test
    void theBrandWrittenApartIsNoDifference() {
        ReadPage a = page(branded("AULA", "Hero 68", "White", "3", "40,00$", 200), total("120,00$"));
        ReadPage b = page(item("AULA Hero 68", "White", "3", "40,00$", 200), total("120,00$"));
        ReviewResult r = review(both(a, b));
        assertThat(r.questions()).extracting(Question::field).doesNotContain(Field.MODEL, Field.MARKING);
        assertThat(only(r)).extracting(Line::title).containsExactly("AULA Hero 68");
    }

    @Test
    void anotherModelBehindTheBrandIsStillAsked() {
        ReadPage a = page(branded("ATK", "U2 V2 Ultimate", "White", "3", "40,00$", 200), total("120,00$"));
        ReadPage b = page(item("ATK U2 V2", "White", "3", "40,00$", 200), total("120,00$"));
        assertThat(review(both(a, b)).questions()).extracting(Question::field).contains(Field.MODEL);
    }

    @Test
    void differentSignsOfTheCurrencyAreAskedAbout() {
        ReadPage a = page(money(item("Миша A9", "Чорний", "x2", "20,00", 200), "UAH"));
        ReadPage b = page(money(item("Миша A9", "Чорний", "x2", "20,00", 200), "USD"));
        ReviewResult r = review(both(a, b));
        assertThat(r.documents()).singleElement().extracting(Document::currency).isNull();
        assertThat(r.questions()).extracting(Question::field).contains(Field.CURRENCY);
    }

    @Test
    void aPageOfTheShopIsNoPurchase() {
        ReadPage order = page(item("Миша A9", "Чорний", "x2", "20,00$", 200), total("40,00$"));
        ReadPage shop = new ReadPage("q2", 1, List.of(money(item("Миша A9 повна назва", "Чорний", "2", "900,00", 200), "UAH"), note("Додати в кошик", null, 900)), List.of());
        ReviewResult r = review(List.of(new PageReadings("q1", order, order, null), new PageReadings("q2", shop, shop, null)));
        assertThat(only(r)).extracting(Line::unitMinor).containsExactly(2000L);
        assertThat(r.questions()).extracting(Question::reason).anyMatch(t -> t.contains("страницу товара"));
        // sent alone it is what the person wants to buy
        assertThat(only(review(List.of(new PageReadings("q2", shop, shop, null))))).hasSize(1);
    }

    @Test
    void ordersAreDividedByThePrintedNumberOfGoods() {
        ReadPage one = new ReadPage("q1", 1, List.of(count("2", 50), item("Миша A9", "Чорний", "x2", "20,00$", 200)), List.of());
        ReadPage two = new ReadPage("q2", 1, List.of(count("3", 50), item("Килимок Zero", "Синій", "x3", "10,00$", 200)), List.of());
        assertThat(review(List.of(new PageReadings("q1", one, one, null), new PageReadings("q2", two, two, null))).documents()).hasSize(2);
    }

    @Test
    void fewerPiecesThanPrintedAreAskedAbout() {
        ReadPage p = page(count("5", 50), item("Миша A9", "Чорний", "x2", "20,00$", 200));
        assertThat(review(both(p, p)).questions()).extracting(Question::reason).anyMatch(t -> t.contains("число штук"));
    }

    @Test
    void aPictureNoReaderCouldReadIsAskedAbout() {
        ReadPage empty = page();
        assertThat(review(both(empty, empty)).questions()).extracting(Question::reason).anyMatch(t -> t.contains("ничего не прочиталось"));
        ReadPage good = new ReadPage("q0", 1, List.of(item("Миша A9", "Чорний", "x2", "20,00$", 200), total("40,00$")), List.of());
        assertThat(review(List.of(new PageReadings("q0", good, good, null), new PageReadings("q1", empty, null, null))).questions())
                .extracting(Question::reason).anyMatch(t -> t.contains("ничего не прочиталось"));
    }

    @Test
    void aColourTakenForAShopBeginsNoOrder() {
        ReadPage a = page(item("Клавіатура R68", null, null, "42,00$", 100), block(Kind.SELLER, "Людовий Лезо", null, null, 300));
        ReadPage b = page(item("Клавіатура R68", null, null, "42,00$", 100), block(Kind.SELLER, "Людовий Lezo", null, null, 300));
        assertThat(only(review(both(a, b)))).hasSize(1);
    }

    @Test
    void anOptionRepeatedInTheNameIsNoDifference() {
        ReadPage a = page(item("Миша A9 Plus", "White", "x1", "20,00$", 200), total("20,00$"));
        ReadPage b = page(item("Миша A9 Plus White", "White", "x1", "20,00$", 200), total("20,00$"));
        assertThat(lines(a, b)).singleElement().extracting(Line::title, Line::variant).containsExactly("Миша A9 Plus", "White");
        assertThat(review(both(a, b)).questions()).extracting(Question::field).doesNotContain(Field.MODEL);
        ReadPage other = page(item("Миша A9 White", "White", "x1", "20,00$", 200), total("20,00$"));
        assertThat(review(both(a, other)).questions()).extracting(Question::field).contains(Field.MODEL);
    }

    @Test
    void aDotInTheModelIsADifference() {
        ReadPage a = page(item("Миша ATK F1 V20", "Чорний", "x1", "20,00$", 200), total("20,00$"));
        ReadPage b = page(item("Миша ATK F1 V2.0", "Чорний", "x1", "20,00$", 200), total("20,00$"));
        assertThat(review(both(a, b)).questions()).extracting(Question::field).contains(Field.MODEL);
    }

    @Test
    void theWordsOfThePromotionTakeNothingElseOutOfTheOption() {
        ReadPage p = page(item("Миша A9", "Plus Чорний Після застосування акцій: 12,00$", "x1", "12,00$", 200));
        assertThat(lines(p, p)).singleElement().extracting(Line::variant).isEqualTo("Plus Чорний");
    }

    @Test
    void deliveryAndCouponsNearThePromotionAreNotThePrice() {
        for (Block other : List.of(block(Kind.FREIGHT, "Доставка з урахуванням акцій: 2,00$", "2,00$", null, 300),
                block(Kind.COUPON, "Знижка після застосування купона -3,00$", "-3,00$", null, 300), block(Kind.DISCOUNT, "Після застосування акцій: -3,00$", "-3,00$", null, 300),
                block(Kind.STRUCK_PRICE, "Доставка: 3,00$ Безкоштовно", "3,00$", null, 300),
                block(Kind.STRUCK_PRICE, "3,00$", "3,00$", null, 400),
                block(Kind.DISCOUNT, "Ви заощадили після застосування акцій: 3,00$", "3,00$", null, 300),
                block(Kind.SERVICE, "Ваша выгода с учетом акций: 3,00$", "3,00$", null, 300))) {
            ReadPage p = page(item("Миша A9", "Чорний", "x1", "12,50$", 200), other);
            assertThat(lines(p, p)).singleElement().extracting(Line::unitMinor).isEqualTo(1250L);
        }
    }

    @Test
    void aSumBetweenTwoGoodsIsNobodysPrice() {
        ReadPage p = page(item("Миша A9", "Чорний", "x1", "20,00$", 100), sum(Kind.STRUCK_PRICE, "15,00$", 220), item("Килимок Zero", "Синій", "x1", "9,00$", 300));
        assertThat(lines(p, p)).extracting(Line::unitMinor).containsExactly(2000L, 900L);
    }

    @Test
    void thePriceOfTheNeighbourIsNotTakenForItsOwn() {
        Block note = note("Після застосування акцій: 12,50$", "12,50$", 320);
        ReadPage p = page(item("Миша A9", "Чорний", "x1", "12,50$", 100), item("Килимок Zero", "Синій", "x1", "15,00$", 300), note, total("25,00$"));
        assertThat(lines(p, p)).extracting(Line::unitMinor).containsExactly(1250L, 1250L);
    }

    @Test
    void aPictureWithOnlyACutEdgeIsAskedAbout() {
        ReadPage one = new ReadPage("q0", 1, List.of(count("1", 50), item("Миша A9", "Чорний", "x1", "10,00$", 200), total("10,00$")), List.of());
        ReadPage two = new ReadPage("q1", null, List.of(), List.of(new Reading.Unread(new Box(0, 900, 1000, 1000), null, "CUT")));
        assertThat(review(List.of(new PageReadings("q0", one, one, null), new PageReadings("q1", two, two, null))).questions()).extracting(Question::field).contains(Field.HOLE);
    }

    @Test
    void theSumOfALineProvesNoQuantity() {
        Block line = new Block(Kind.ITEM, "Миша A9", new Box(30, 200, 970, 290), "Миша A9", null, "Чорний", null, null, "x1", null, null, "30,00$", null, "USD", "item",
                null, false, false);
        ReadPage p = page(count("2", 50), line, total("30,00$"));
        assertThat(review(both(p, p)).questions()).extracting(Question::reason).anyMatch(t -> t.contains("число штук"));
    }

    @Test
    void anOrderWithButtonsOfTheShopIsStillAnOrder() {
        ReadPage goods = new ReadPage("q0", 2, List.of(item("Миша A9", "Чорний", "x1", "20,00$", 100), note("Добавить в корзину", null, 200),
                item("Килимок Zero", "Синій", "x1", "10,00$", 400), note("Добавить в корзину", null, 500)), List.of());
        ReadPage sum = new ReadPage("q1", 0, List.of(total("30,00$")), List.of());
        assertThat(only(review(List.of(new PageReadings("q0", goods, goods, null), new PageReadings("q1", sum, sum, null))))).hasSize(2);
    }

    private static ReadPage page(Block... blocks) {
        return new ReadPage("q1", null, List.of(blocks), List.of());
    }

    private static List<PageReadings> both(ReadPage a, ReadPage b) {
        return List.of(new PageReadings(a.pageId(), a, b, null));
    }

    private static List<Line> lines(ReadPage a, ReadPage b) {
        return only(review(both(a, b)));
    }

    private static List<Line> only(ReviewResult r) {
        assertThat(r.documents()).hasSize(1);
        return r.documents().getFirst().lines();
    }

    private static ReviewResult review(List<PageReadings> all) {
        return REVIEW.evaluate(new ReviewInput(all, Map.of(), List.of(), List.of(), Facts.NONE, Map.of("USD", new BigDecimal("45")), List.of(), Map.of(), Map.of(),
                Map.of(), Set.of(), Abilities.NONE, LocalDate.of(2026, 12, 30)));
    }

    private static Block item(String title, String variant, String qty, String unit, int top) {
        return branded(null, title, variant, qty, unit, top);
    }

    private static Block branded(String brand, String title, String variant, String qty, String unit, int top) {
        return new Block(Kind.ITEM, title + " " + variant, new Box(30, top, 970, top + 90), title, null, variant, null, brand, qty, null, unit, null, null,
                unit.contains("$") ? "USD" : null, "item", null, false, false);
    }

    private static Block money(Block b, String currency) {
        return new Block(b.kind(), b.raw(), b.box(), b.title(), null, b.variant(), null, b.sku(), b.qty(), null, b.unitPrice(), null, null, currency, "item", null, false, false);
    }

    private static Block note(String raw, String amount, int top) {
        return block(Kind.SERVICE, raw, amount, null, top);
    }

    private static Block count(String n, int top) {
        return block(Kind.ITEM_COUNT, n + " товарів", null, n, top);
    }

    private static Block total(String amount) {
        return sum(Kind.TOTAL, amount, 900);
    }

    private static Block sum(Kind k, String amount, int top) {
        return block(k, amount, amount, null, top);
    }

    private static Block block(Kind k, String raw, String amount, String qty, int top) {
        return new Block(k, raw, new Box(600, top, 970, top + 30), null, null, null, null, null, qty, null, null, null, amount, amount == null ? null : "USD",
                k == Kind.TOTAL ? "order" : "item", null, false, false);
    }

    private static Dictionary dictionary() {
        try (InputStream in = Dictionary.class.getResourceAsStream("/procurement/evidence/dictionary-1.txt")) {
            return Dictionary.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
