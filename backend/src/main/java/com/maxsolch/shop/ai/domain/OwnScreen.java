package com.maxsolch.shop.ai.domain;

import java.util.List;

/**
 * Objects whose AI results are decided on their own screen, not in «ИИ-задачи → Проверить»: the reading of a supply's
 * pictures and the cards of its new goods. {@code SUPPLY_DRAFT} and {@code SUPPLY_FILES} are the drafts and invoices of
 * the former supplies section; their tasks stay in «История». A new feature of the same kind adds its subject type here.
 */
public final class OwnScreen {

    public static final List<String> SUBJECTS = List.of("SUPPLY_DRAFT", "SUPPLY_FILES", "SUPPLY_V4", "SUPPLY_CARD");

    private OwnScreen() {
    }
}
