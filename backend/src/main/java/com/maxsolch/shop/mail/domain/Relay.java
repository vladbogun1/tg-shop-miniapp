package com.maxsolch.shop.mail.domain;

/**
 * A mailing service the shop writes through from its own domain. The order here is the order they are asked in; what
 * none of them takes goes from the shop's mailbox.
 */
public enum Relay {

    RESEND(1, "Resend", 100, true),
    BREVO(2, "Brevo", 300, false);

    private final int row;
    private final String title;
    private final int dailyLimit;
    private final boolean tellsUsage;

    Relay(int row, String title, int dailyLimit, boolean tellsUsage) {
        this.row = row;
        this.title = title;
        this.dailyLimit = dailyLimit;
        this.tellsUsage = tellsUsage;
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

    /** Its answers name how many letters of the day are used up; otherwise the shop counts its own. */
    public boolean tellsUsage() {
        return tellsUsage;
    }
}
