package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.SupplyCards.CardAnswer;
import com.maxsolch.shop.procurement.domain.SupplyCards.Part;
import com.maxsolch.shop.procurement.domain.SupplyCards.State;
import com.maxsolch.shop.procurement.domain.SupplyCards.Work;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SupplyCardsTest {

    @Test
    void aPartMadeAgainLeavesTheRestAndRemembersWhatWasBefore() {
        Work first = asked(SupplyCards.NONE, EnumSet.allOf(Part.class)).works().get("a").done(offer("Мышь", "Текст"));

        Work second = asked(SupplyCards.NONE.put("a", first), Set.of(Part.TEXT)).works().get("a").done(offer("Другая", "Новый"));

        assertThat(second.offer().title()).containsEntry("ru", "Мышь");
        assertThat(second.offer().description()).containsEntry("ru", "Новый");
        assertThat(second.previous().description()).containsEntry("ru", "Текст");
    }

    @Test
    void anEmptyAnswerTakesNothingAway() {
        Work first = asked(SupplyCards.NONE, EnumSet.allOf(Part.class)).works().get("a").done(offer("Мышь", "Текст"));

        Work second = asked(SupplyCards.NONE.put("a", first), EnumSet.allOf(Part.class)).works().get("a").done(offer(null, null));

        assertThat(second.offer().title()).containsEntry("ru", "Мышь");
        assertThat(second.offer().photos()).containsExactly("https://x/1.jpg");
    }

    @Test
    void aStoppedWorkReturnsToWhatWasReady() {
        SupplyCards ready = SupplyCards.NONE.put("a", asked(SupplyCards.NONE, Set.of(Part.TEXT)).works().get("a").done(offer("Мышь", "Текст")));

        SupplyCards again = asked(ready, Set.of(Part.TEXT));
        assertThat(again.busy()).isTrue();
        assertThat(again.stop("a").busy()).isFalse();
        assertThat(again.stop("a").works().get("a").state()).isEqualTo(State.DONE);
        assertThat(asked(SupplyCards.NONE, Set.of(Part.TEXT)).stop("a").works()).isEmpty();
    }

    @Test
    void theRuleOfThePriceIsTwiceThePurchaseInWholeTens() {
        assertThat(RetailPrice.suggested(49_662)).isEqualTo(99_000);
        assertThat(RetailPrice.suggested(10_250)).isEqualTo(21_000);
        assertThat(RetailPrice.suggested(0)).isEqualTo(1_000);
    }

    private static SupplyCards asked(SupplyCards c, Set<Part> parts) {
        return c.ask("a", 1, parts);
    }

    private static CardAnswer offer(String title, String text) {
        return new CardAnswer(null, null, null, null, null, null, title == null ? null : Map.of("ru", title), text == null ? null : Map.of("ru", text), null, null,
                title == null ? null : List.of("https://x/1.jpg"), null, null);
    }
}
