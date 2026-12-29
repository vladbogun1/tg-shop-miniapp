package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.ShopItem;
import com.maxsolch.shop.procurement.domain.evidence.OcrPage.Abilities;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.TypedLine;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CardGroup;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Line;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Member;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Which new lines become one card, what its variants are called, and when a new variant is offered instead of a new card. */
class NewCardsTest {

    private static final Dictionary DICTIONARY = dictionary();
    private static final VariantParser PARSER = new VariantParser(DICTIONARY);
    private static final UUID PAD = new UUID(0, 1);

    private final List<TypedLine> typed = new ArrayList<>();
    private final List<ShopItem> shop = new ArrayList<>();
    private Facts facts = Facts.NONE;
    private Set<String> known = Set.of();

    @Test
    void oneModelOfOneColourIsOneCardWhateverElseDiffers() {
        fresh("a", "X-Raypad Origin Pro 黑色 soft", "筒装");
        fresh("b", "X-Raypad Origin Pro 黑色 xsoft", "筒装");
        fresh("c", "X-Raypad Origin Pro 白色 soft", "筒装");

        List<CardGroup> cards = cards();

        assertThat(cards).hasSize(2);
        assertThat(cards.getFirst().lines()).containsExactly(new Member("a", "Soft"), new Member("b", "XSoft"));
        assertThat(cards.get(1).lines()).containsExactly(new Member("c", null));
    }

    @Test
    void everythingThatDiffersGoesIntoTheNameOfTheVariant() {
        fresh("a", "X-Raypad Origin Pro 黑色 soft", "筒装");
        fresh("b", "X-Raypad Origin Pro 黑色 xsoft", "конверт");

        assertThat(cards().getFirst().lines()).extracting(Member::variant).containsExactly("Soft / Тубус", "XSoft / Конверт");
    }

    @Test
    void theSameGoodsOnTwoLinesAreOneCardWithoutVariants() {
        fresh("a", "ZQ4 Pro", "黑色");
        fresh("b", "ZQ4 Pro", "黑");

        assertThat(cards()).singleElement().satisfies(c -> assertThat(c.lines()).containsExactly(new Member("a", null), new Member("b", null)));
    }

    @Test
    void anotherModelOrGenerationIsAnotherCard() {
        fresh("a", "ZQ4 Pro", "黑色");
        fresh("b", "ZQ4 Pro Max", "黑色");
        fresh("c", "ATK A9 Plus 2.0", "黑色");
        fresh("d", "ATK A9 Plus 3.0", "黑色");

        assertThat(cards()).hasSize(4);
    }

    @Test
    void aPersonPartsAndJoinsAndNamesTheVariants() {
        fresh("a", "ZQ4 Pro", "黑色");
        fresh("b", "ZQ4 Pro", "黑色");
        fresh("c", "Something else", null);
        facts = facts.with("b", Field.CARD, Facts.OWN, null).with("c", Field.CARD, "a", null).with("c", Field.VARIANT, "С донглом", null);

        List<CardGroup> cards = cards();

        assertThat(cards).extracting(CardGroup::key).containsExactly("a", "b");
        assertThat(cards.getFirst().lines()).contains(new Member("c", "С донглом"));
        assertThat(cards.get(1).title()).isNotEqualTo(cards.getFirst().title());
    }

    @Test
    void linesPutToEachOtherDoNotLoopForever() {
        fresh("a", "ZQ4 Pro", "黑色");
        fresh("b", "Something else", null);
        facts = facts.with("a", Field.CARD, "b", null).with("b", Field.CARD, "a", null);

        assertThat(cards()).flatExtracting(CardGroup::lines).hasSize(2);
    }

    @Test
    void theCardKeepsTheKeyItWasWorkedOnUnder() {
        fresh("a", "ZQ4 Pro", "黑色");
        fresh("b", "ZQ4 Pro", "黑色");
        known = Set.of("b");

        assertThat(cards().getFirst().key()).isEqualTo("b");

        known = Set.of();
        facts = facts.with(Facts.card("b"), Field.CARD_TITLE, "Мышь", null);
        assertThat(cards().getFirst().key()).isEqualTo("b");
    }

    @Test
    void aMissingExecutionOfAKnownCardIsOfferedAsItsVariant() {
        offer(new UUID(1, 1), "X-Raypad Origin Pro чёрный", "Soft / Конверт");
        fresh("a", "X-Raypad Origin Pro 黑色 soft", "筒装");

        assertThat(lines().getFirst().fresh()).isEqualTo(PAD + "/NEW");
    }

    @Test
    void anotherColourIsOfferedAsACardOfItsOwn() {
        offer(new UUID(1, 1), "X-Raypad Origin Pro чёрный", "Soft / Конверт");
        fresh("a", "X-Raypad Origin Pro 白色 soft", "конверт");

        assertThat(lines().getFirst().fresh()).isEqualTo("NEW");
    }

    @Test
    void aNewVariantGoesToTheExistingCardAndHasAName() {
        offer(new UUID(1, 1), "X-Raypad Origin Pro чёрный", "Soft / Конверт");
        line("a", "X-Raypad Origin Pro 黑色 soft", "筒装", PAD + "/NEW");

        assertThat(lines().getFirst().proofs().get(Field.PRODUCT).status()).isEqualTo(Proof.Status.MANUAL);
        assertThat(cards()).singleElement().satisfies(c -> {
            assertThat(c.productId()).isEqualTo(PAD);
            assertThat(c.lines()).containsExactly(new Member("a", "Soft / Тубус"));
        });
    }

    @Test
    void aVariantOfAnotherColourOrOneThatExistsNeedsAReason() {
        offer(new UUID(1, 1), "X-Raypad Origin Pro чёрный", "Soft / Конверт");
        line("a", "X-Raypad Origin Pro 白色 soft", "конверт", PAD + "/NEW");
        line("b", "X-Raypad Origin Pro 黑色 soft", "конверт", PAD + "/NEW");

        assertThat(lines()).allSatisfy(l -> assertThat(l.proofs().get(Field.PRODUCT).status()).isEqualTo(Proof.Status.BLOCKED));
    }

    @Test
    void theColourIsAPartOfTheNameUnlessTheNameSaysIt() {
        fresh("a", "QX3C7A4F", "Black / Soft");
        fresh("b", "QX3C7A4F white", "White");

        assertThat(cards()).extracting(ReviewResult.CardGroup::title).containsExactly("QX3C7A4F Black", "QX3C7A4F white");
    }

    @Test
    void aNewCardForGoodsTheShopHasNeedsAReasonEvenWhenAVagueCardFitsToo() {
        offer(null, "QX3C7A4F Black", null);
        shop.add(new ShopItem(new UUID(0, 2), null, PARSER.offer("Товар 1802967f", null), false));
        fresh("a", "QX3C7A4F", "Black");

        Line l = lines().getFirst();
        assertThat(l.match().candidates()).singleElement().satisfies(c -> assertThat(c.offer().productId()).isEqualTo(PAD));
        assertThat(l.proofs().get(Field.PRODUCT).status()).isEqualTo(Proof.Status.BLOCKED);
    }

    private void fresh(String key, String title, String variant) {
        line(key, title, variant, "NEW");
    }

    private void line(String key, String title, String variant, String product) {
        typed.add(new TypedLine(key, null, title, variant));
        facts = facts.with(key, Field.PRODUCT, product, null).with(key, Field.NAME, "LOOKED", null).with(key, Field.QTY, "1", null);
    }

    private void offer(UUID variant, String title, String name) {
        shop.add(new ShopItem(PAD, variant, PARSER.offer(title, name), false));
    }

    private List<Line> lines() {
        return review().documents().getFirst().lines();
    }

    private List<CardGroup> cards() {
        return review().cards();
    }

    private ReviewResult review() {
        return new Review(DICTIONARY).evaluate(new ReviewInput(List.of(), Map.of(), List.of(), typed, facts, Map.of(), shop, Map.of(), Map.of(), Map.of(), known,
                Abilities.NONE, LocalDate.of(2026, 12, 27)));
    }

    private static Dictionary dictionary() {
        try (var in = new ClassPathResource("procurement/evidence/dictionary-1.txt").getInputStream()) {
            return Dictionary.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
