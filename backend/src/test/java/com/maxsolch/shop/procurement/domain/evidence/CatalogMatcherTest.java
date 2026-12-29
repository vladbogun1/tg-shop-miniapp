package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Match;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.ShopItem;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Outcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The names are invented after the real ones: what a line says, and which execution of the shop it may mean. */
class CatalogMatcherTest {

    private static final Dictionary DICTIONARY = dictionary();
    private final VariantParser parser = new VariantParser(DICTIONARY);
    private final CatalogMatcher matcher = new CatalogMatcher(DICTIONARY);
    private final Map<UUID, String> names = new HashMap<>();

    static Dictionary dictionary() {
        try (InputStream in = CatalogMatcherTest.class.getResourceAsStream("/procurement/evidence/dictionary-1.txt")) {
            return Dictionary.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ATK A9 Plus 2.0                      | a9 plus          | GENERATION | 2.0
            ATK A9 Plus 3.0 белая                | a9 plus          | GENERATION | 3.0
            Attack Shark R68HE 湖绿               | r68 he           | COLOR      | LAKE_GREEN
            Attack Shark R68 HE Lake Green       | r68 he           | COLOR      | LAKE_GREEN
            美加狮TITAN75turbo磁轴键盘 极夜黑        | titan75 turbo    | COLOR      | BLACK
            Madlions Titan 75 Turbo чёрная       | titan75 turbo    | COLOR      | BLACK
            烈空 F1V3 大师版 + 粉                  | f1 v3 ultimate+  | COLOR      | PINK
            ATK F1 V3 Ultimate+ розовая          | f1 v3 ultimate+  | COLOR      | PINK
            ATTACK SHARK X11PROV2                | x11 pro v2       | COLOR      |
            V6s 熊猫白3955                         | v6 s             | COLOR      | PANDA_WHITE
            Origin Pro 细面 XSOFT 筒装             | pro              | BASE       | XSOFT
            Origin Pro Extra Soft                | pro              | BASE       | XSOFT
            Origin Pro X-Soft                    | pro              | BASE       | XSOFT
            Origin Pro Soft                      | pro              | BASE       | SOFT
            Origin Pro 细面                       | pro              | SURFACE    | FINE
            Origin Pro 粗面                       | pro              | SURFACE    | COARSE
            Origin Pro 筒装                       | pro              | PACKAGING  | TUBE
            Origin Pro                           | pro              | PACKAGING  |
            ZQ4 Pro 黑色 490*420*4MM               | zq4 pro          | SIZE       | 490x420
            Zpmax ZQ4 Pro 490×420 чёрный         | zq4 pro          | SIZE       | 490x420
            黑色 20粒装                             |                  | SET_SIZE   | 20
            Клавиатура 120-клавиш                |                  | SET_SIZE   | 120
            1 шт. KZ Premium                     |                  | SET_SIZE   |
            ATTACK SHARK X11PROV2 C              | x11 pro v2       | COLOR      |
            """)
    void aNameIsTakenApart(String name, String model, Feature feature, String value) {
        ParsedVariant p = parser.offer(name, null);

        assertThat(p.model()).containsExactlyInAnyOrder(model == null ? new String[0] : model.split(" "));
        assertThat(p.feature(feature)).isEqualTo(value);
    }

    @Test
    void theChosenOptionWinsOverATitleThatListsEverything() {
        ParsedVariant p = parser.line("ATK X1V2/X1 Air 黑色 白色 Soft Xsoft", "X1 Air 白色");

        assertThat(p.model()).containsExactlyInAnyOrder("x1", "air");
        assertThat(p.feature(Feature.COLOR)).isEqualTo("WHITE");
        assertThat(p.feature(Feature.BASE)).isNull();
        assertThat(p.unclear()).containsExactly(Feature.BASE);
    }

    @Test
    void onlyAnotherGenerationInTheShopIsNoMatchButIsShown() {
        Match m = match("ATK A9 Plus 3.0 白色", null, "ATK A9 Plus 2.0 белая");

        assertThat(m.outcome()).isEqualTo(Outcome.NONE);
        assertThat(m.near()).hasSize(1);
        assertThat(m.question()).isEqualTo(QuestionCode.Q7);
    }

    @Test
    void anotherSortOfThingIsNeitherACandidateNorAlike() {
        Match m = match("ATTACK SHARK C03 键盘线", "白色", "Ковер Attack Shark berry", "Attack Shark R85 HE клавиатура белая");

        assertThat(m.outcome()).isEqualTo(Outcome.NONE);
        assertThat(m.near()).isEmpty();
    }

    @Test
    void nextToTheSameCodeTheRestOfTheBrandIsNotOffered() {
        Match m = match("ATTACK SHARK R85 HE 磁轴机械键盘 RT", "白色", "Клавиатура Attack Shark розовая ягода", "Клавиатура Attack Shark R85 HE белая",
                "Клавиатура Attack Shark");
        assertThat(m.candidates()).extracting(c -> names.get(c.offer().productId())).contains("Клавиатура Attack Shark R85 HE белая");
        assertThat(m.candidates()).allMatch(CatalogMatcher.Candidate::close);

        Match brand = match("ATK Nebula 无线鼠标", "黑色", "Мышь ATK Blazing Sky чёрная");
        assertThat(brand.candidates()).singleElement().satisfies(c -> assertThat(c.close()).isFalse());
    }

    @Test
    void aFullySaidExecutionIsTakenByItself() {
        Match m = match("ATK A9 Plus 3.0", "白色", "ATK A9 Plus 2.0 белая", "ATK A9 Plus 3.0 белая", "ATK A9 Plus 3.0 чёрная", "ATK A9 белая");

        assertThat(name(m)).isEqualTo("ATK A9 Plus 3.0 белая");
    }

    @Test
    void anUnsaidGenerationIsAskedEvenWithOneCandidate() {
        Match m = match("ATK ...", "Белый A9 PLUS", "ATK A9 Plus 3.0 белая", "ATK A9 Plus 3.0 чёрная");

        assertThat(m.outcome()).isEqualTo(Outcome.ASK);
        assertThat(m.question()).isEqualTo(QuestionCode.Q4);
        assertThat(m.candidates()).hasSize(1);
    }

    @Test
    void softInTheTitleAndTubeInTheVariantMakeOneExecution() {
        String[] shop = {"X-Raypad Origin Pro Soft чёрный;Конверт", "X-Raypad Origin Pro Soft чёрный;Тубус",
                "X-Raypad Origin Pro XSoft чёрный;Конверт", "X-Raypad Origin Pro XSoft чёрный;Тубус"};

        assertThat(name(match("X-Raypad Origin Pro 黑色 XSOFT 筒装", null, shop))).isEqualTo("X-Raypad Origin Pro XSoft чёрный;Тубус");
        assertThat(name(match("X-Raypad Origin Pro 黑色 soft 筒装", null, shop))).isEqualTo("X-Raypad Origin Pro Soft чёрный;Тубус");
    }

    @Test
    void anUnsaidPackagingIsAskedAndStandardIsNotTakenForTheEnvelope() {
        String[] shop = {"X-Raypad Origin Pro Soft чёрный;Конверт", "X-Raypad Origin Pro Soft чёрный;Тубус"};

        Match silent = match("X-Raypad Origin Pro 黑色 soft", null, shop);
        assertThat(silent.outcome()).isEqualTo(Outcome.ASK);
        assertThat(silent.question()).isEqualTo(QuestionCode.Q6);

        Match standard = match("X-Raypad Origin Pro 黑色 soft 普通包装", null, shop);
        assertThat(standard.outcome()).isEqualTo(Outcome.ASK);
        assertThat(standard.candidates()).hasSize(1);
    }

    @Test
    void theSameBrandWrittenApartIsTheSameWord() {
        assertThat(name(match("Xraypad Origin Pro", "黑色 soft 筒装", "X-Raypad Origin Pro Soft чёрный;Тубус", "X Raypad Origin Pro Soft белый;Тубус")))
                .isEqualTo("X-Raypad Origin Pro Soft чёрный;Тубус");
    }

    @Test
    void whatOnlyTheCardIsSilentAboutIsNotAskedOfTheOrder() {
        Match m = match("ZQ4 Pro 黑色", null, "ZQ4 Pro");

        assertThat(m.outcome()).isEqualTo(Outcome.ASK);
        assertThat(m.question()).isEqualTo(QuestionCode.Q7);
    }

    @Test
    void aCardWithACommonWordOnlyDoesNotChooseTheQuestion() {
        Match m = match("ZQ4 Pro 490*420", null, "ZQ4 Pro 490×420 Zpmax", "Pro чёрный");

        assertThat(m.candidates()).hasSize(1);
        assertThat(m.question()).isEqualTo(QuestionCode.Q7);
    }

    @Test
    void aDifferenceIsSaidInWords() {
        assertThat(matcher.differences(parser.line("CM02 灰色", null), parser.offer("CM02 белый", null))).containsExactly("цвет (серый / белый)");
    }

    @Test
    void anotherColourAndAnotherSurfaceAreThrownOut() {
        assertThat(match("ATK A9 Plus 白色", null, "ATK A9 Plus чёрная").outcome()).isEqualTo(Outcome.NONE);
        assertThat(match("Origin 细面 黑色", null, "Origin 粗面 чёрный").outcome()).isEqualTo(Outcome.NONE);
        assertThat(match("Origin 筒装 黑色", null, "Origin чёрный;Конверт").outcome()).isEqualTo(Outcome.NONE);
    }

    @Test
    void aSpecialColourwayNextToThePlainOneIsAskedNotExcluded() {
        Match m = match("Attack Shark R68HE", "зелёный", "Attack Shark R68 HE Lake Green");

        assertThat(m.outcome()).isEqualTo(Outcome.ASK);
        assertThat(m.question()).isEqualTo(QuestionCode.Q5);
    }

    @Test
    void aClippedNameIsNeverChosenByItself() {
        Match m = match("ATK A9 ...", null, "ATK A9", "ATK A9 Plus");

        assertThat(m.outcome()).isEqualTo(Outcome.ASK);
        assertThat(m.candidates()).hasSize(2);
        assertThat(match("Мышь ATK ...", "A9 Plus 白色", "ATK A9 Plus белая").outcome()).isEqualTo(Outcome.EXACT);
    }

    @Test
    void aBrandGluedToTheCodeIsACandidate() {
        Match m = match("WALLHACKSP-005 510x440mm", null, "WALLHACK SP-005 510×440", "WALLHACK SP-004 510×440");

        assertThat(m.outcome()).isEqualTo(Outcome.ASK);
        assertThat(m.candidates()).hasSize(1);
    }

    @Test
    void aTwoColouredThingNamedByOneColourIsAsked() {
        Match m = match("V9 Pro", "黑金", "V9 Pro чёрные", "V9 Pro белые");

        assertThat(m.outcome()).isEqualTo(Outcome.ASK);
        assertThat(m.candidates()).hasSize(1);
        assertThat(m.question()).isEqualTo(QuestionCode.Q5);
    }

    @Test
    void twoIdenticalCardsAreNeverChosenBetween() {
        Match m = match("ATK A9 Plus 白色", null, "ATK A9 Plus белая", "Мышь ATK A9 Plus белая");

        assertThat(m.outcome()).isEqualTo(Outcome.ASK);
        assertThat(m.question()).isEqualTo(QuestionCode.Q7);
    }

    @Test
    void anArchivedCardIsShownButNotTaken() {
        ShopItem old = new ShopItem(UUID.randomUUID(), null, parser.offer("ATK A9 Plus белая", null), true);

        assertThat(matcher.match(parser.line("ATK A9 Plus 白色", null), List.of(old)).outcome()).isEqualTo(Outcome.ASK);
    }

    @Test
    void aSetOf120KeysIsNotTheSetOf108() {
        assertThat(match("PAN Ice 黑色 120键", null, "Кейкапы PAN Ice чёрные, 108 клавиш").outcome()).isEqualTo(Outcome.NONE);
    }

    @Test
    void anUnknownWordOnEitherSideForbidsAnAutomaticChoice() {
        assertThat(match("ATK A9 Plus Aurora 白色", null, "ATK A9 Plus белая").outcome()).isEqualTo(Outcome.ASK);
        assertThat(match("ATK A9 Plus 白色", null, "ATK Dragonfly A9 Plus белая").outcome()).isEqualTo(Outcome.ASK);
    }

    private Match match(String title, String option, String... shop) {
        List<ShopItem> offers = new ArrayList<>();
        for (String s : shop) {
            String[] p = s.split(";");
            UUID id = UUID.randomUUID();
            names.put(id, s);
            offers.add(new ShopItem(id, p.length > 1 ? UUID.randomUUID() : null, parser.offer(p[0], p.length > 1 ? p[1] : null), false));
        }
        return matcher.match(parser.line(title, option), offers);
    }

    private String name(Match m) {
        assertThat(m.outcome()).as("%s", m).isEqualTo(Outcome.EXACT);
        return names.get(m.exact().productId());
    }
}
