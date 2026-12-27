package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.Question.Place;

import java.util.List;
import java.util.Map;

/**
 * {@code supply_lines.facts}: where the line is on the pictures and which readings its values stand on.
 *
 * @param basis the fingerprints a person's word is tied to, by field
 */
public record LineBasis(int schemaVersion, List<Place> places, Map<Field, String> basis) {

    public LineBasis {
        places = places == null ? List.of() : List.copyOf(places);
        basis = basis == null ? Map.of() : Map.copyOf(basis);
    }
}
