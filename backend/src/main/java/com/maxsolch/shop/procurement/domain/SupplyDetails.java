package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Question;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.TypedLine;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Blocker;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code supplies.details}: what people said (the only thing here that cannot be computed again) and what the last
 * review of the supply left to do.
 *
 * @param legacy        carried over from the old screen: there were no readings and no facts
 * @param facts         by {@link Facts#key}
 * @param typed         lines added by hand
 * @param shipment      how the goods travel; null — nothing was said
 * @param closings      what was given up of the fixed order
 * @param rates         the official rates taken so far, by currency; a rate a person typed is a fact
 */
public record SupplyDetails(int schemaVersion, Boolean legacy, Long legacyCreator, Map<String, Fact> facts, List<TypedLine> typed,
                            Map<String, DayRate> rates, List<Question> questions, List<Blocker> blockers, Tally tally,
                            SupplyCards cards, SupplyShipment shipment, List<SupplyClosing> closings) {

    public static final SupplyDetails EMPTY = new SupplyDetails(1, null, null, null, null, null, null, null, null, null, null, null);

    public record DayRate(BigDecimal rate, LocalDate on) {
    }

    /**
     * @param looks   lines a person has not looked at yet, though nothing contradicts them
     * @param netUah  what the goods cost after the discounts, kopecks; null — not known yet
     */
    public record Tally(int lines, int units, int looks, int fresh, Long netUah) {
        public static final Tally NONE = new Tally(0, 0, 0, 0, null);
    }

    public SupplyDetails {
        facts = facts == null ? Map.of() : Map.copyOf(facts);
        typed = typed == null ? List.of() : List.copyOf(typed);
        rates = rates == null ? Map.of() : Map.copyOf(rates);
        questions = questions == null ? List.of() : List.copyOf(questions);
        blockers = blockers == null ? List.of() : List.copyOf(blockers);
        tally = tally == null ? Tally.NONE : tally;
        cards = cards == null ? SupplyCards.NONE : cards;
        closings = closings == null ? List.of() : List.copyOf(closings);
    }

    public Facts said() {
        return new Facts(facts);
    }

    /** @param changes a null value takes the fact away: what was read counts again */
    public SupplyDetails with(Map<String, Fact> changes) {
        Map<String, Fact> m = new HashMap<>(facts);
        changes.forEach((k, v) -> {
            if (v == null) {
                m.remove(k);
            } else {
                m.put(k, v);
            }
        });
        return new SupplyDetails(schemaVersion, legacy, legacyCreator, m, typed, rates, questions, blockers, tally, cards, shipment, closings);
    }

    public SupplyDetails typed(List<TypedLine> lines) {
        return new SupplyDetails(schemaVersion, legacy, legacyCreator, facts, lines, rates, questions, blockers, tally, cards, shipment, closings);
    }

    public SupplyDetails rate(String currency, DayRate rate) {
        Map<String, DayRate> m = new HashMap<>(rates);
        m.put(currency, rate);
        return new SupplyDetails(schemaVersion, legacy, legacyCreator, facts, typed, m, questions, blockers, tally, cards, shipment, closings);
    }

    public SupplyDetails reviewed(List<Question> open, List<Blocker> stops, Tally sums) {
        return new SupplyDetails(schemaVersion, legacy, legacyCreator, facts, typed, rates, open, stops, sums, cards, shipment, closings);
    }

    public SupplyDetails cards(SupplyCards next) {
        return new SupplyDetails(schemaVersion, legacy, legacyCreator, facts, typed, rates, questions, blockers, tally, next, shipment, closings);
    }

    public SupplyDetails shipped(SupplyShipment next) {
        return new SupplyDetails(schemaVersion, legacy, legacyCreator, facts, typed, rates, questions, blockers, tally, cards, next, closings);
    }

    public SupplyDetails closings(List<SupplyClosing> next) {
        return new SupplyDetails(schemaVersion, legacy, legacyCreator, facts, typed, rates, questions, blockers, tally, cards, shipment, next);
    }
}
