package com.maxsolch.shop.procurement.domain.evidence;

/** What tells one sellable execution of a model from another. The model itself is {@link ParsedVariant#model()}. */
public enum Feature {
    GENERATION, COLOR, SURFACE, BASE, PACKAGING, SIZE, CUT, SET_SIZE, CONNECTOR, MICROPHONE;

    /** The question that asks for it: the model code, the colour, or what is written on the marking. */
    public QuestionCode question() {
        return switch (this) {
            case COLOR -> QuestionCode.Q5;
            case GENERATION -> QuestionCode.Q4;
            default -> QuestionCode.Q6;
        };
    }
}
