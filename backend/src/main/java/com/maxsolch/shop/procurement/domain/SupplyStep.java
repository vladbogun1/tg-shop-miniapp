package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Blocker;

import java.util.List;

/** The one thing to do next: the big button of the screen. The order of the constants of a draft is the order of the work. */
public enum SupplyStep {
    WAIT_READING, ADD_GOODS, ANSWER, LOOK, CHOOSE_PRODUCT, SET_RATE, CHECK_MONEY, FINISH_DEFERRED, FIX, RECEIVE, NOTHING;

    public static SupplyStep of(Supply.Phase phase, List<Blocker> blockers) {
        return switch (phase) {
            case READING -> WAIT_READING;
            case REVIEW -> review(blockers);
            case FIXED, PARTIAL -> RECEIVE;
            case RECEIVED, CANCELLED, MERGED -> NOTHING;
        };
    }

    private static SupplyStep review(List<Blocker> blockers) {
        return blockers.stream().map(SupplyStep::of).min(java.util.Comparator.naturalOrder()).orElse(FIX);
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
