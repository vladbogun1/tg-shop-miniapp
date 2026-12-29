package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Blocker;

import java.util.List;

/** The one thing to do next: the big button of the screen. The order of the constants of a draft is the order of the work. */
public enum SupplyStep {
    WAIT_READING, ADD_GOODS, ANSWER, LOOK, CHOOSE_PRODUCT, SET_RATE, CHECK_MONEY, FINISH_DEFERRED, FIX,
    /** open a box, or go on counting the open one */
    RECEIVE,
    /** decide about the things put aside */
    RESOLVE,
    ENTER_FREIGHT,
    COMPLETE_CARDS,
    PUBLISH,
    NOTHING;

    /** The bill of the delivery. LATER — it is waited for, but its day has not come. */
    public enum Bill { NONE, DUE, LATER }

    /**
     * Where a fixed supply stands.
     *
     * @param counting   a box is open
     * @param aside      units nobody has decided about
     * @param incomplete some goods lie in stock hidden, and their card is not ready to be shown
     * @param hidden     some goods lie in stock hidden, and nobody has said it should be so
     */
    public record Goods(Supply.Phase phase, boolean counting, int aside, Bill bill, boolean incomplete, boolean hidden) {
    }

    public static SupplyStep ofDraft(Supply.Phase phase, List<Blocker> blockers) {
        return phase == Supply.Phase.READING ? WAIT_READING : blockers.stream().map(SupplyStep::of).min(java.util.Comparator.naturalOrder()).orElse(FIX);
    }

    /** What stops the goods goes first. A bill that has not come yet cannot be entered, so it does not stand before the cards. */
    public static SupplyStep ofFixed(Goods g) {
        if (g.phase() == Supply.Phase.CANCELLED || g.phase() == Supply.Phase.MERGED) {
            return NOTHING;
        }
        if (g.counting()) {
            return RECEIVE;
        }
        if (g.aside() > 0) {
            return RESOLVE;
        }
        if (g.phase().expected()) {
            return RECEIVE;
        }
        if (g.bill() == Bill.DUE) {
            return ENTER_FREIGHT;
        }
        if (g.incomplete()) {
            return COMPLETE_CARDS;
        }
        if (g.hidden()) {
            return PUBLISH;
        }
        return g.bill() == Bill.LATER ? ENTER_FREIGHT : NOTHING;
    }

    private static SupplyStep of(Blocker b) {
        return switch (b) {
            case NO_LINES -> ADD_GOODS;
            case QUESTIONS -> ANSWER;
            case UNCONFIRMED -> LOOK;
            case NO_PRODUCT -> CHOOSE_PRODUCT;
            case NO_RATE -> SET_RATE;
            case MONEY -> CHECK_MONEY;
            case DEFERRED -> FINISH_DEFERRED;
        };
    }
}
