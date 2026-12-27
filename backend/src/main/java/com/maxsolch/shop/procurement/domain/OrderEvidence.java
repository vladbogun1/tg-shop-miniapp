package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney;
import com.maxsolch.shop.procurement.domain.evidence.Proof;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.AmountRow;

import java.util.List;
import java.util.Map;

/**
 * {@code supply_documents.evidence}: how the head of the order was made out.
 *
 * @param key  the order among the pictures of the supply: what people said about it is kept under this key
 * @param twin another supply with the same order number
 */
public record OrderEvidence(int schemaVersion, String key, String seller, Long totalMinor, String totalBasis, Map<Field, Proof> proofs,
                            List<AmountRow> amounts, List<InvoiceMoney.Problem> problems, Long twin) {

    public static final OrderEvidence NONE = new OrderEvidence(1, null, null, null, null, null, null, null, null);

    public OrderEvidence {
        proofs = proofs == null ? Map.of() : Map.copyOf(proofs);
        amounts = amounts == null ? List.of() : List.copyOf(amounts);
        problems = problems == null ? List.of() : List.copyOf(problems);
    }
}
