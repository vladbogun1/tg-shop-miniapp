package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.infra.SupplyLookups;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** One order of a supplier lives in one supply: who else has its number, and taking the numbers back with a supply that returns. */
@Component
class SupplyOrderNumbers {

    /** A shorter number says too little without its supplier. */
    private static final int LEAST = 6;

    private final SupplyLookups lookups;
    private final SupplyJson json;

    SupplyOrderNumbers(SupplyLookups lookups, SupplyJson json) {
        this.lookups = lookups;
        this.json = json;
    }

    /** The other live supply with this number; null — none. */
    Long twin(long supplyId, String orderNo, byte[] key) {
        String bare = orderNo == null ? "" : orderNo.toUpperCase(Locale.ROOT).replaceAll("[^0-9A-Z]", "");
        Optional<Long> found = bare.length() < LEAST && key == null ? Optional.empty()
                : lookups.sameOrder(bare.length() < LEAST ? null : bare, key, supplyId);
        return found.orElse(null);
    }

    /** The supply is live again. A number somebody else has taken meanwhile stops it; a repeat that was agreed to stays agreed. */
    void take(long supplyId, List<SupplyDocument> docs) {
        Set<String> own = new HashSet<>();
        for (SupplyDocument d : docs) {
            if (!d.live()) {
                continue;
            }
            Long twin = twin(supplyId, d.getOrderNo(), d.getOrderKey());
            if (twin != null && !twin.equals(json.read(d.getEvidence(), OrderEvidence.class).twin())) {
                throw new DomainException.Conflict(SupplyError.DUPLICATE_ORDER).withDetails(Map.of("supply", String.valueOf(twin)));
            }
            d.orderLive(twin == null && (d.getOrderKey() == null || own.add(HexFormat.of().formatHex(d.getOrderKey()))));
        }
    }
}
