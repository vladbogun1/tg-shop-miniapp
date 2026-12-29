package com.maxsolch.shop.notification.app;

import com.maxsolch.shop.notification.domain.Notice;

import java.util.Locale;

/**
 * The module that owns a kind of outbox message writes its text right before it goes out, from the data as it is at
 * that moment: a queue place that was bought or lost meanwhile gives null, and the message is dropped.
 */
public interface NoticeWriter {

    boolean writes(String kind);

    /** The message in the customer's language; null when there is nothing to say any more. */
    CustomerBot.Dm write(Notice notice, Locale locale);
}
