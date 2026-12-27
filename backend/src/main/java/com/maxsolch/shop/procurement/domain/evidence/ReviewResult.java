package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Question.Place;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What the shop would get if the supply were fixed now, how every value is proved, and what is still to be asked.
 *
 * @param closer rows worth one closer look of the AI before a person is asked
 */
public record ReviewResult(List<Document> documents, List<Question> questions, List<CloserLook> closer, Set<Blocker> blockers) {

    public boolean ready() {
        return blockers.isEmpty();
    }

    public enum Blocker { NO_LINES, QUESTIONS, UNCONFIRMED, MONEY, NO_RATE, NO_PRODUCT, DEFERRED }

    /** @param item goods, not a row of money */
    public record CloserLook(String pageId, String rowKey, boolean item, Box box) {
    }

    /**
     * @param proofs     of the document itself; the lines have their own
     * @param totalBasis the fingerprint of the printed totals, for a typed one
     */
    public record Document(String key, String seller, String orderNo, LocalDate orderedOn, String currency, Long totalMinor,
                           List<AmountRow> amounts, List<Line> lines, InvoiceMoney.Invoice money, Map<Field, Proof> proofs, String totalBasis) {
    }

    /** @param belongs ORDER, DELIVERY, INCLUDED or the key of a line; null — not known yet */
    public record AmountRow(String key, Reading.Kind kind, String text, long amountMinor, String belongs, Place place) {
    }

    /**
     * @param basis   the fingerprints of the readings a person confirms or corrects, by field
     * @param product null — not chosen; {@link Choice#fresh} — a card to be created
     */
    public record Line(String key, List<Place> places, String title, String titleRu, String variant, String variantRu,
                       Integer qty, Long unitMinor, Long grossMinor, boolean skipped, ParsedVariant facts,
                       CatalogMatcher.Match match, Choice product, Map<Field, Proof> proofs, Map<Field, String> basis) {

        public boolean settled() {
            return skipped || proofs.values().stream().allMatch(p -> p.status().settled());
        }
    }

    public record Choice(UUID productId, UUID variantId, boolean fresh) {
        public static final String NEW = "NEW";

        /** «NEW», «product» or «product/variant». */
        public static Choice parse(String s) {
            if (NEW.equals(s)) {
                return new Choice(null, null, true);
            }
            String[] p = s.split("/");
            return new Choice(UUID.fromString(p[0]), p.length > 1 ? UUID.fromString(p[1]) : null, false);
        }
    }
}
