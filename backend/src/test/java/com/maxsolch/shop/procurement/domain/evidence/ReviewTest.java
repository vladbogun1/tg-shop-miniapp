package com.maxsolch.shop.procurement.domain.evidence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.ShopItem;
import com.maxsolch.shop.procurement.domain.evidence.OcrPage.Abilities;
import com.maxsolch.shop.procurement.domain.evidence.OcrPage.Word;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Block;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.Reading.ReadPage;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Known;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Overlap;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.PageReadings;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Remembered;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Blocker;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Document;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Line;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The whole core on made-up orders: what is proved, what is asked and what never happens by itself. */
class ReviewTest {

    private static final Dictionary DICTIONARY = dictionary();
    private static final Review REVIEW = new Review(DICTIONARY);
    private static final VariantParser PARSER = new VariantParser(DICTIONARY);
    private static final UUID BLACK = new UUID(0, 1);
    private static final UUID WHITE = new UUID(0, 2);
    private static final List<ShopItem> SHOP = List.of(offer(BLACK, "Мышь ZQ4 Pro чёрная"), offer(WHITE, "Мышь ZQ4 Pro белая"));

    private final Map<String, Block> closer = new HashMap<>();
    private final List<Overlap> overlaps = new ArrayList<>();
    private final Map<String, Known> prices = new HashMap<>();
    private final Map<String, Remembered> memory = new HashMap<>();
    private Facts facts = Facts.NONE.with(Facts.SUPPLY, Field.FREIGHT, "FREE", null);
    private Abilities can = Abilities.NONE;

    @Test
    void agreedReadingsAndAnExactTotalNeedOnlyOneLookAtTheName() {
        ReviewResult r = one(page(item("ZQ4 Pro", "黑色", "x2", "¥199.00", 100), total("¥398.00")));

        Line l = line(r);
        assertThat(r.questions()).isEmpty();
        assertThat(l.proofs().get(Field.QTY).status()).isEqualTo(Proof.Status.PROVEN);
        assertThat(l.proofs().get(Field.UNIT).status()).isEqualTo(Proof.Status.PROVEN);
        assertThat(l.product().productId()).isEqualTo(BLACK);
        assertThat(l.proofs().get(Field.NAME).status()).isEqualTo(Proof.Status.UNCONFIRMED);
        assertThat(r.blockers()).containsExactly(Blocker.UNCONFIRMED);

        facts = facts.with(l.key(), Field.NAME, "YES", l.basis().get(Field.NAME));
        assertThat(one(page(item("ZQ4 Pro", "黑色", "x2", "¥199.00", 100), total("¥398.00"))).ready()).isTrue();
    }

    @Test
    void readersWhoDisagreeAboutTheColourAskForACloserLookAndThenAPerson() {
        ReadPage a = page(item("ZQ4 Pro", "黑色", "x1", "¥199.00", 100), total("¥199.00"));
        ReadPage b = page(item("ZQ4 Pro", "白色", "x1", "¥199.00", 100), total("¥199.00"));
        ReviewResult r = two(a, b);

        assertThat(r.closer()).singleElement().satisfies(c -> assertThat(c.rowKey()).isEqualTo("p1-a0"));
        assertThat(r.questions()).singleElement().satisfies(q -> {
            assertThat(q.code()).isEqualTo(QuestionCode.Q5);
            assertThat(q.reason()).contains("黑色").contains("白色");
        });
        closer.put("p1-a0", item("ZQ4 Pro", "黑色", "x1", "¥199.00", 100));
        assertThat(two(a, b).closer()).isEmpty();
        assertThat(two(a, b).questions()).extracting(Question::code).containsExactly(QuestionCode.Q5);

        facts = facts.with("p1-a0", Field.COLOR, "чёрная", two(a, b).questions().getFirst().basis());
        assertThat(line(two(a, b)).product().productId()).isEqualTo(BLACK);
        assertThat(two(a, b).ready()).isTrue();
    }

    @Test
    void thePartsOfALineCarryItsDiscountToTheCentAndAnotherNumberPutsThemTogetherAgain() {
        Block[] paper = {item("ZQ4 Pro", "黑色", "x3", "¥199.00", 100), amount(Kind.COUPON, "-¥10.00", null), total("¥587.00")};
        Line whole = line(one(page(paper)));
        facts = facts.with(whole.key(), Field.SPLIT, "1,2", LineParts.basis(3))
                .with(LineParts.key(whole.key(), 2), Field.PRODUCT, WHITE.toString(), whole.basis().get(Field.PRODUCT));

        ReviewResult r = one(page(paper));
        assertThat(lines(r)).extracting(Line::key).containsExactly(whole.key() + "/1", whole.key() + "/2");
        assertThat(lines(r)).extracting(Line::grossMinor).containsExactly(19_900L, 39_800L);
        assertThat(lines(r)).extracting(l -> l.product().productId()).containsExactly(BLACK, WHITE);
        InvoiceMoney.Invoice money = r.documents().getFirst().money();
        assertThat(money.lines()).extracting(InvoiceMoney.LineMoney::netMinor).containsExactly(19_567L, 39_133L);
        assertThat(money.lines()).extracting(InvoiceMoney.LineMoney::discountMinor).containsExactly(333L, 667L);
        assertThat(money.total()).isEqualTo(InvoiceMoney.Total.EXACT);

        paper[0] = item("ZQ4 Pro", "黑色", "x4", "¥199.00", 100);
        assertThat(lines(one(page(paper)))).singleElement().satisfies(l -> assertThat(l.qty()).isEqualTo(4));
    }

    @Test
    void anAnswerForOtherReadingsIsForgotten() {
        facts = facts.with("p1-a0", Field.COLOR, "чёрная", "stale");
        ReviewResult r = two(page(item("ZQ4 Pro", "黑色", "x1", "¥199.00", 100)), page(item("ZQ4 Pro", "白色", "x1", "¥199.00", 100)));
        assertThat(r.questions()).extracting(Question::code).contains(QuestionCode.Q5);
    }

    @Test
    void aWrongDigitIsResolvedByThePrintedSumOfTheLineOnly() {
        Block a = sum(item("ZQ4 Pro", "黑色", "x2", "¥199.00", 100), "¥398.00");
        Block b = sum(item("ZQ4 Pro", "黑色", "x2", "¥190.00", 100), "¥398.00");
        assertThat(line(two(page(a), page(b))).unitMinor()).isEqualTo(19900);

        ReviewResult open = two(page(item("ZQ4 Pro", "黑色", "x2", "¥199.00", 100), total("¥398.00")),
                page(item("ZQ4 Pro", "黑色", "x2", "¥190.00", 100), total("¥398.00")));
        assertThat(line(open).unitMinor()).as("the total of the order does not choose between the readings").isNull();
        assertThat(open.questions()).extracting(Question::field).containsExactly(Field.UNIT);
    }

    @Test
    void theSameWrongNumberInBothReadingsIsCaughtByTheTotal() {
        ReviewResult r = one(page(item("ZQ4 Pro", "黑色", "x1", "¥19.00", 100), total("¥199.00")));
        assertThat(r.questions()).singleElement().satisfies(q -> {
            assertThat(q.field()).isEqualTo(Field.TOTAL);
            assertThat(q.reason()).contains("180.00");
        });
        assertThat(r.blockers()).contains(Blocker.MONEY);
    }

    @Test
    void ourOwnRecognizerContradictsTwoAgreedReadings() {
        can = new Abilities(true, false);
        OcrPage ocr = new OcrPage("p1", List.of(new Word("¥199.00", 0.99, new Box(700, 110, 900, 150)), new Word("x1", 0.99, new Box(700, 160, 900, 190))));
        ReadPage p = page(item("ZQ4 Pro", "黑色", "x1", "¥199.00", 100));
        Line l = line(evaluate(List.of(new PageReadings("p1", p, p, ocr))));
        assertThat(l.proofs().get(Field.UNIT).status()).isEqualTo(Proof.Status.PROVEN);

        OcrPage extra = new OcrPage("p1", List.of(new Word("¥75.00", 0.99, new Box(700, 600, 900, 640))));
        assertThat(evaluate(List.of(new PageReadings("p1", p, p, extra))).questions()).extracting(Question::code).contains(QuestionCode.Q3);
    }

    @Test
    void aLineOnlyOneReaderSawStaysAndIsAskedAbout() {
        Block mouse = item("ZQ4 Pro", "黑色", "x1", "¥199.00", 100);
        Block pad = item("PAN Dots", "红色", "x1", "¥75.00", 400);
        ReviewResult r = two(page(mouse, total("¥274.00")), page(mouse, pad, total("¥274.00")));
        assertThat(lines(r)).hasSize(2);
        assertThat(r.closer()).extracting(ReviewResult.CloserLook::rowKey).containsExactly("p1-b1");
    }

    @Test
    void twoEqualGoodsOnOnePictureAreTwoPurchases() {
        Block x = item("ZQ4 Pro", "黑色", "x1", "¥199.00", 100);
        ReviewResult r = one(page(x, item("ZQ4 Pro", "黑色", "x1", "¥199.00", 400), total("¥398.00")));
        assertThat(lines(r)).hasSize(2);
        assertThat(r.questions()).isEmpty();
    }

    @Test
    void goodsOnTheSeamOfTwoPicturesAreAskedAboutAndNeverChosenByTheTotal() {
        List<PageReadings> pages = seam("¥199.00");
        ReviewResult r = evaluate(pages);
        assertThat(lines(r)).hasSize(4);
        assertThat(r.questions()).extracting(Question::code).containsExactly(QuestionCode.Q2);

        String basis = r.questions().getFirst().basis();
        facts = facts.with("p1+p2", Field.REPEAT, "ONE", basis);
        ReviewResult once = evaluate(pages);
        assertThat(lines(once)).hasSize(3);
        assertThat(lines(once).get(1).places()).hasSize(2);
        assertThat(once.documents().getFirst().money().total()).isEqualTo(InvoiceMoney.Total.EXACT);
        facts = facts.with("p1+p2", Field.REPEAT, "TWO", basis);
        assertThat(lines(evaluate(pages))).hasSize(4);
    }

    @Test
    void anOverlapProvedByThePicturesJoinsTheRepeatedLine() {
        overlaps.add(new Overlap("p1", "p2", 580, 260));
        ReviewResult r = evaluate(seam("¥199.00"));
        assertThat(lines(r)).hasSize(3);
        assertThat(r.questions()).isEmpty();
    }

    @Test
    void aRowCutByTheEdgeOfAStripIsOneLineAndTheNextLikeItIsAnother() {
        Block upper = boxed(item("ZQ4 Pro", "黑色", "x1", "¥199.00", 0), 700, 840);
        overlaps.add(new Overlap("p1", "p2", 740, 260));
        Block cutRest = boxed(item("ZQ4 Pro", "黑色", "x1", "¥199.00", 0), 0, 100);
        Block another = boxed(item("ZQ4 Pro", "黑色", "x1", "¥199.00", 0), 110, 250);

        assertThat(lines(evaluate(List.of(same("p1", page("p1", upper)), same("p2", page("p2", cutRest, total("¥199.00"))))))).hasSize(1);
        assertThat(lines(evaluate(List.of(same("p1", page("p1", upper)), same("p2", page("p2", another, total("¥398.00"))))))).hasSize(2);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"订单编号 9000000000000000101 复制, 9000000000000000101", "Order No. TB-123/45, TB-123/45",
            "№ 111-A, 111-A", "订单号:1234 5678 9012, 1234 5678 9012", "без номера, без номера"})
    void theLabelIsNotAPartOfTheOrderNumber(String printed, String number) {
        assertThat(SupplyOrderKey.number(printed)).isEqualTo(number);
    }

    private static Block boxed(Block b, int top, int bottom) {
        return new Block(b.kind(), b.raw(), new Reading.Box(0, top, 1000, bottom), b.title(), b.titleRu(), b.variant(), b.variantRu(), b.sku(), b.qty(),
                b.setSize(), b.unitPrice(), b.lineTotal(), b.amount(), b.currency(), b.scope(), b.included(), b.cutTop(), b.cutBottom());
    }

    @Test
    void theSameModelAtAnotherPriceIsAnotherPurchase() {
        ReviewResult r = evaluate(seam("¥189.00"));
        assertThat(lines(r)).hasSize(4);
        assertThat(r.questions()).extracting(Question::code).doesNotContain(QuestionCode.Q2);
    }

    @Test
    void aLineTornBetweenPicturesIsPutTogetherAfterOneAnswer() {
        Block top = cut(item("ZQ4 Pro", "黑色", null, null, 900), false, true);
        Block rest = cut(item(null, "黑色", "x1", "¥199.00", 0), true, false);
        List<PageReadings> pages = List.of(same("p1", page("p1", top)), same("p2", page("p2", rest, total("¥199.00"))));
        ReviewResult r = evaluate(pages);
        assertThat(r.questions()).extracting(Question::code).contains(QuestionCode.Q2);
        facts = facts.with("p1+p2", Field.REPEAT, "ONE", r.questions().getFirst().basis());
        assertThat(lines(evaluate(pages))).singleElement().satisfies(l -> {
            assertThat(l.title()).isEqualTo("ZQ4 Pro");
            assertThat(l.grossMinor()).isEqualTo(19900);
        });
    }

    @Test
    void severalOrdersInOneUploadAreSeveralDocuments() {
        Block x = item("ZQ4 Pro", "黑色", "x1", "¥199.00", 300);
        Block y = item("ZQ4 Pro", "白色", "x1", "¥99.00", 700);
        ReviewResult above = one(page(head(Kind.ORDER_NO, "№ 111-A"), x, total("¥199.00"), head(Kind.SELLER, "Shop B"), head(Kind.ORDER_NO, "№ 222"), y, total("¥99.00")));
        ReviewResult under = one(page(x, total("¥199.00"), head(Kind.ORDER_NO, "111A"), head(Kind.SELLER, "Shop B"), y, total("¥99.00"), head(Kind.ORDER_NO, "222")));
        for (ReviewResult r : List.of(above, under)) {
            assertThat(r.documents()).hasSize(2);
            assertThat(r.documents().get(1).seller()).isEqualTo("Shop B");
            assertThat(r.documents()).allSatisfy(d -> assertThat(d.money().total()).isEqualTo(InvoiceMoney.Total.EXACT));
        }
    }

    @Test
    void aCouponIsAppliedTheOnlyWayThatMeetsTheTotal() {
        Block x = item("ZQ4 Pro", "黑色", "x2", "¥100.00", 100);
        Document off = one(page(x, amount(Kind.COUPON, "-¥20.00", null), total("¥180.00"))).documents().getFirst();
        assertThat(off.lines().getFirst().grossMinor()).isEqualTo(20000);
        assertThat(off.money().lines().getFirst().netMinor()).isEqualTo(18000);
        Document in = one(page(x, amount(Kind.COUPON, "-¥20.00", null), total("¥200.00"))).documents().getFirst();
        assertThat(in.amounts().getFirst().belongs()).isEqualTo("INCLUDED");

        ReviewResult unclear = one(page(x, amount(Kind.COUPON, "-¥20.00", null), amount(Kind.COUPON, "-¥20.00", null), total("¥180.00")));
        assertThat(unclear.questions()).extracting(Question::code).containsOnly(QuestionCode.Q10);
        ReviewResult noTotal = one(page(x, amount(Kind.COUPON, "-¥20.00", null)));
        assertThat(noTotal.questions()).extracting(Question::code).contains(QuestionCode.Q10);
    }

    @Test
    void aCouponIsNotAskedAboutWhenNoAnswerMeetsTheTotal() {
        Block x = item("ZQ4 Pro", "黑色", "x2", "¥100.00", 100);
        ReviewResult r = one(page(x, amount(Kind.COUPON, "-¥20.00", null), total("¥150.00")));
        assertThat(r.questions()).extracting(Question::field).containsExactly(Field.TOTAL);
        assertThat(r.questions().getFirst().reason()).contains("разница -30.00");
    }

    @Test
    void aStrangePriceNeedsAReasonAndAFreeLineToo() {
        prices.put(BLACK.toString(), new Known(50_000L, List.of()));
        ReviewResult r = one(page(item("ZQ4 Pro", "黑色", "x1", "¥199.00", 100), total("¥199.00")));
        assertThat(r.questions()).extracting(Question::code).containsExactly(QuestionCode.Q9);
        assertThat(one(page(item("ZQ4 Pro", "黑色", "x1", "¥0.00", 100), total("¥0.00"))).questions()).extracting(Question::code).containsExactly(QuestionCode.Q12);
    }

    @Test
    void aChosenCardThatContradictsTheOrderNeedsAReason() {
        ReadPage p = page(item("ZQ4 Pro", "黑色", "x1", "¥199.00", 100), total("¥199.00"));
        String basis = line(one(p)).basis().get(Field.PRODUCT);
        facts = facts.with("p1-a0", Field.PRODUCT, WHITE.toString(), basis);
        assertThat(one(p).questions()).extracting(Question::field).containsExactly(Field.PRODUCT_REASON);
        facts = facts.with("p1-a0", Field.PRODUCT, "NEW", basis);
        assertThat(one(p).questions()).as("the card already exists").extracting(Question::field).containsExactly(Field.PRODUCT_REASON);
        facts = facts.with("p1-a0", Field.PRODUCT_REASON, "другая прошивка", basis);
        assertThat(one(p).questions()).isEmpty();
    }

    @Test
    void onlyAVerifiedMemoryChoosesACardByItself() {
        ReadPage p = page(item("游戏鼠标", "款式一", "x1", "¥199.00", 100), total("¥199.00"));
        memory.put(MemoryRule.hex(7L, "游戏鼠标", "款式 一"), new Remembered(WHITE, null, false));
        assertThat(line(one(p)).product()).isNull();
        memory.put(MemoryRule.hex(7L, "游戏鼠标", "款式 一"), new Remembered(WHITE, null, true));
        assertThat(line(one(p)).product()).as("the seller is not known").isNull();
        facts = facts.with(one(p).documents().getFirst().key(), Field.SELLER, "Seller ", null);
        assertThat(line(one(p)).product().productId()).isEqualTo(WHITE);
        assertThat(one(p).ready()).isTrue();
    }

    @Test
    void whatNobodyReadBlocksTheSupply() {
        ReadPage a = page(item("ZQ4 Pro", "黑色", "x1", "¥199.00", 100), total("¥199.00"));
        ReadPage b = new ReadPage("p1", 2, a.blocks(), List.of());
        assertThat(two(a, b).questions()).extracting(Question::code).containsExactly(QuestionCode.Q3);
    }

    @Test
    void theSameInputGivesTheSameResult() {
        assertThat(evaluate(seam("¥199.00"))).isEqualTo(evaluate(seam("¥199.00")));
    }

    @Test
    void numbersThatCanBeReadInTwoWaysAreNotRead() {
        assertThat(Printed.money("¥1,234.50")).isEqualTo(123450);
        assertThat(Printed.money("-￥ 20")).isEqualTo(2000);
        assertThat(Printed.money("199,5 zł")).isEqualTo(19950);
        assertThat(Printed.money("1.234")).isNull();
        assertThat(Printed.money("199 x2")).isNull();
        assertThat(Printed.count("×12")).isEqualTo(12);
        assertThat(Printed.count("数量：3件")).isEqualTo(3);
        assertThat(Printed.count("x0")).isNull();
        assertThat(Printed.count("2 / 3")).isNull();
    }

    @Test
    void anAnswerAboutOtherPagesIsRefused() throws Exception {
        ObjectMapper json = new ObjectMapper();
        String good = "{\"pages\":[{\"pageId\":\"p1\",\"visibleItemCount\":1,\"blocks\":[{\"kind\":\"ITEM\",\"bbox\":[0,10,900,5],\"qty\":2}],\"unresolved\":[]}]}";
        Block b = ReadingJson.parse(json.readTree(good).get("pages"), Set.of("p1")).pages().getFirst().blocks().getFirst();
        assertThat(b.qty()).isEqualTo("2");
        assertThat(b.box()).isNull();
        assertThatThrownBy(() -> ReadingJson.parse(json.readTree(good).get("pages"), Set.of("p2"))).isInstanceOf(ReadingJson.Unusable.class);
        assertThatThrownBy(() -> ReadingJson.parse(json.readTree(good).get("pages"), Set.of("p1", "p2"))).isInstanceOf(ReadingJson.Unusable.class);
        assertThatThrownBy(() -> ReadingJson.parse(json.readTree(good.replace("ITEM\"", "GIFT\"")).get("pages"), Set.of("p1"))).isInstanceOf(ReadingJson.Unusable.class);
    }

    private static List<PageReadings> seam(String below) {
        ReadPage p1 = page("p1", item("ZQ4 Pro", "白色", "x1", "¥189.00", 200), item("ZQ4 Pro", "黑色", "x1", "¥199.00", 600));
        ReadPage p2 = page("p2", item("ZQ4 Pro", "黑色", "x1", below, 50), item("ZQ4 Pro", "白色", "x2", "¥189.00", 400), total("¥766.00"));
        return List.of(same("p1", p1), same("p2", p2));
    }

    private ReviewResult one(ReadPage p) {
        return two(p, p);
    }

    private ReviewResult two(ReadPage a, ReadPage b) {
        return evaluate(List.of(new PageReadings("p1", a, b, null)));
    }

    private ReviewResult evaluate(List<PageReadings> pages) {
        return REVIEW.evaluate(new ReviewInput(pages, closer, overlaps, List.of(), facts, Map.of("CNY", new BigDecimal("6.2")), SHOP, prices, Map.of("seller", 7L), memory, Set.of(), can,
                LocalDate.of(2026, 12, 27)));
    }

    private static PageReadings same(String id, ReadPage p) {
        return new PageReadings(id, p, p, null);
    }

    private static List<Line> lines(ReviewResult r) {
        return r.documents().stream().flatMap(d -> d.lines().stream()).toList();
    }

    private static Line line(ReviewResult r) {
        return lines(r).getFirst();
    }

    private static ReadPage page(Block... blocks) {
        return page("p1", blocks);
    }

    private static ReadPage page(String id, Block... blocks) {
        return new ReadPage(id, null, Arrays.asList(blocks), List.of());
    }

    private static Block item(String title, String variant, String qty, String unit, int top) {
        return new Block(Kind.ITEM, title, new Box(0, top, 1000, top + 100), title, null, variant, null, null, qty, null, unit, null, null, "¥", null, null, false, false);
    }

    private static Block sum(Block b, String total) {
        return new Block(b.kind(), b.raw(), b.box(), b.title(), null, b.variant(), null, null, b.qty(), null, b.unitPrice(), total, null, "¥", null, null, false, false);
    }

    private static Block cut(Block b, boolean top, boolean bottom) {
        return new Block(b.kind(), b.raw(), b.box(), b.title(), null, b.variant(), null, null, b.qty(), null, b.unitPrice(), null, null, "¥", null, null, top, bottom);
    }

    private static Block total(String amount) {
        return amount(Kind.TOTAL, amount, null);
    }

    private static Block head(Kind k, String text) {
        return amount(k, null, text);
    }

    private static Block amount(Kind k, String amount, String raw) {
        return new Block(k, raw == null ? amount : raw, null, null, null, null, null, null, null, null, null, null, amount, "¥", null, null, false, false);
    }

    private static ShopItem offer(UUID id, String title) {
        return new ShopItem(id, null, PARSER.offer(title, null), false);
    }

    private static Dictionary dictionary() {
        try (InputStream in = Dictionary.class.getResourceAsStream("/procurement/evidence/dictionary-1.txt")) {
            return Dictionary.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
