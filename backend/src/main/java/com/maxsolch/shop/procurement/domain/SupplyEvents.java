package com.maxsolch.shop.procurement.domain;

import java.time.LocalDate;

/** Facts about the supplies for those who act after the commit. */
public final class SupplyEvents {

    private SupplyEvents() {
    }

    /**
     * The goods are in a currency whose rate for that day is not known yet: the bank is asked outside the transaction.
     *
     * @param version of the supply before the command that noticed it: one question to the bank per command
     */
    /** @param words the memory key, hex */
    public record MemoryRevoked(String words, long supplyId, long version) {
    }

    public record RateNeeded(long supplyId, long version, String currency, LocalDate on) {
    }
}
