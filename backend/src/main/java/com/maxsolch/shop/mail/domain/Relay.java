package com.maxsolch.shop.mail.domain;

/**
 * A mailing service the shop writes through from its own domain. The order here is the order they are asked in; what
 * none of them takes goes from the shop's mailbox.
 */
public enum Relay {

    RESEND(1, "Resend", 100);

    private final int row;
    private final String title;
    private final int dailyLimit;

    Relay(int row, String title, int dailyLimit) {
        this.row = row;
        this.title = title;
        this.dailyLimit = dailyLimit;
    }

    /** {@code mail_resend.id}: the table is older than the second service. */
    public int row() {
        return row;
    }

    public String title() {
        return title;
    }

    /** Letters a day on the free plan, the day is in UTC. */
    public int dailyLimit() {
        return dailyLimit;
    }
}
