package com.maxsolch.shop.procurement.domain.evidence;

import java.util.List;

/**
 * One thing a person must say. Nothing is preselected and no guess is shown for a number.
 *
 * @param scope  what it is about: a line, a document, a seam or a hole key, {@link Facts#SUPPLY}
 * @param basis  the fingerprint of the grounds: an answer given for other grounds does not count
 * @param places where to look
 */
public record Question(QuestionCode code, String scope, Field field, String reason, String prompt, Answer answer,
                       List<Choice> choices, List<Place> places, String consequence, String basis) {

    public enum Answer { CHOICE, MONEY, COUNT, TEXT, PRODUCT }

    public record Choice(String value, String label) {
    }

    public record Place(String pageId, Reading.Box box) {
    }

    public String id() {
        return code + ":" + scope + ":" + field;
    }
}
