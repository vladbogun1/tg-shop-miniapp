package com.maxsolch.shop.procurement.domain.evidence;

import java.util.List;

/** Why a value is believed, or why it is not. */
public record Proof(Field field, Status status, String value, String rule, List<String> conflicts) {

    /** Rises when a rule changes its meaning: a saved proof says which rules it was made by. */
    public static final int RULES = 1;

    public enum Status {
        /** an independent reading, an equality of printed numbers or a verified link says the same */
        PROVEN,
        /** a person said it */
        MANUAL,
        /** the readings of the AI agree and nothing else speaks for it: one look of a person is needed */
        UNCONFIRMED,
        QUESTION,
        BLOCKED;

        public boolean settled() {
            return this == PROVEN || this == MANUAL;
        }

        Status worst(Status o) {
            return compareTo(o) >= 0 ? this : o;
        }
    }

    static Proof of(Field f, Status s, Object value, String rule, String... conflicts) {
        return new Proof(f, s, value == null ? null : value.toString(), rule, List.of(conflicts));
    }
}
