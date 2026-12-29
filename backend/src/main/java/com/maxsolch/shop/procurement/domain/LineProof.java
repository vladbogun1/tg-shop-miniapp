package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher;
import com.maxsolch.shop.procurement.domain.evidence.Feature;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.Proof;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * {@code supply_lines.proof}: why the values of the line are believed and which cards of the shop it may mean.
 *
 * @param fit  cards nothing contradicts
 * @param near the closest of those that do contradict: shown before a second card is made by mistake
 * @param fresh how to add what the shop has not, as a choice of the product; null — not clear
 */
public record LineProof(int schemaVersion, Map<Field, Proof> proofs, List<Card> fit, List<Card> near, String fresh) {

    /**
     * @param missing what the card says and the line does not
     * @param close   {@link CatalogMatcher.Candidate#close()}
     */
    public record Card(UUID productId, UUID variantId, Set<Feature> missing, Set<String> doubts, boolean close) {

        public static Card of(CatalogMatcher.Candidate c) {
            return new Card(c.offer().productId(), c.offer().variantId(), c.missing(), c.doubts(), c.close());
        }
    }

    public LineProof {
        proofs = proofs == null ? Map.of() : Map.copyOf(proofs);
        fit = fit == null ? List.of() : List.copyOf(fit);
        near = near == null ? List.of() : List.copyOf(near);
    }

    public boolean settled() {
        return proofs.values().stream().allMatch(p -> p.status().settled());
    }
}
