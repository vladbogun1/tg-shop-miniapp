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
 * @param cards  what is to be created in the shop
 */
public record ReviewResult(List<Document> documents, List<Question> questions, List<CloserLook> closer, Set<Blocker> blockers,
                           List<CardGroup> cards) {

    public boolean ready() {
        return blockers.isEmpty();
    }

    public enum Blocker { NO_LINES, QUESTIONS, UNCONFIRMED, MONEY, NO_RATE, NO_PRODUCT, DEFERRED }

    /**
     * One card to be created, or an existing one that gets new variants.
     *
     * @param key       of the line it is known by
     * @param productId the existing card; null — a new one
     */
    public record CardGroup(String key, UUID productId, String title, List<Member> lines) {
    }

    /** @param variant null — the card has no variants */
    public record Member(String line, String variant) {
    }

    /** @param item goods, not a row of money */
    public record CloserLook(String pageId, String rowKey, boolean item, Box box) {
    }

    /**
     * @param supplierId in the list of the shop; null — unknown there
     * @param proofs     of the document itself; the lines have their own
     * @param totalBasis the fingerprint of the printed totals, for a typed one
     */
    public record Document(String key, String seller, Long supplierId, String orderNo, LocalDate orderedOn, String currency, Long totalMinor,
                           List<AmountRow> amounts, List<Line> lines, InvoiceMoney.Invoice money, Map<Field, Proof> proofs, String totalBasis) {
    }

    /** @param belongs ORDER, DELIVERY, INCLUDED or the key of a line; null — not known yet */
    public record AmountRow(String key, Reading.Kind kind, String text, long amountMinor, String belongs, Place place) {

        /** It changes what is paid; the others are already in the prices or nobody knows. */
        boolean counts() {
            return belongs != null && !DocumentMoney.INCLUDED.equals(belongs) && !Facts.UNKNOWN.equals(belongs);
        }

        /** Paid on top of the goods: these are what {@link InvoiceMoney.Invoice#chargesMinor()} adds up. */
        public boolean onTop() {
            return kind.charges() && counts();
        }
    }

    /**
     * @param basis   the fingerprints of the readings a person confirms or corrects, by field
     * @param product null — not chosen; {@link Choice#fresh} — a card or a variant to be created
     * @param fresh   how to add it when the shop has no such execution: a {@link Choice}; null — not clear
     */
    public record Line(String key, List<Place> places, String title, String titleRu, String variant, String variantRu,
                       Integer qty, Long unitMinor, Long grossMinor, boolean skipped, ParsedVariant facts,
                       CatalogMatcher.Match match, Choice product, Map<Field, Proof> proofs, Map<Field, String> basis, String fresh) {

        /** Only such lines are in the money of the document, in the same order. */
        public boolean priced() {
            return !skipped && qty != null && grossMinor != null;
        }

        public boolean settled() {
            return skipped || proofs.values().stream().allMatch(p -> p.status().settled());
        }
    }

    public record Choice(UUID productId, UUID variantId, boolean fresh) {
        public static final String NEW = "NEW";

        /** «NEW», «product», «product/variant» or «product/NEW» — a variant to be added. */
        public static Choice parse(String s) {
            if (NEW.equals(s)) {
                return new Choice(null, null, true);
            }
            String[] p = s.split("/");
            if (p.length > 1 && NEW.equals(p[1])) {
                return new Choice(UUID.fromString(p[0]), null, true);
            }
            return new Choice(UUID.fromString(p[0]), p.length > 1 ? UUID.fromString(p[1]) : null, false);
        }
    }
}
