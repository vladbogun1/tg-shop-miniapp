package com.maxsolch.shop.seller.app;

import java.util.Map;

/** The money that went through each seller; read by the {@code finance} module. */
public interface SellerTurnover {

    /**
     * @param receivedMinor real money in, less the money given back
     * @param expectedMinor the unpaid rest of its open orders
     * @param toShip        its orders without a waybill yet
     */
    record Money(long receivedMinor, long expectedMinor, int toShip) {

        public static final Money NONE = new Money(0, 0, 0);

        public long takenMinor() {
            return receivedMinor + expectedMinor;
        }
    }

    /** The calendar year of the shop's zone, by seller id; one without money may be missing. */
    Map<String, Money> of(int year);
}
