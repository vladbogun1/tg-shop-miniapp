package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrection;
import com.maxsolch.shop.procurement.app.SupplyCorrectionViews.SupplyCorrectionKind;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyLine;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One kind of a correction: writes only what was wrong. The expenses, the sums and the profit after it are the same for all kinds. */
interface CorrectionStep {

    /** @param own the goods of the supply; it and its batch are locked */
    record Work(Supply supply, PreorderBatch batch, List<SupplyLine> own, SupplyCorrection asked, Instant now) {
    }

    /**
     * @param about    what was wrong, for the history
     * @param lineId   null — not about one line
     * @param warnings what a person has to look at besides it
     */
    record Righted(String about, Long lineId, String was, String became, List<String> warnings) {
    }

    SupplyCorrectionKind kind();

    /** Cards whose shelf it touches: they are locked before anything is read. */
    default List<UUID> goods(Work w) {
        return List.of();
    }

    /** @return null — it was right already, nothing is written */
    Righted apply(Work w);
}
