package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.translation.domain.ContentLocale;

import java.util.Locale;

/**
 * @param returnTo SITE (back to the order page on the site) or MINIAPP (a page that sends the
 *                 customer back to Telegram). Default: SITE for site sessions, MINIAPP otherwise.
 * @param locale   uk | ru | en — the site URL to come back to
 * @param display  PAGE (redirect / new window, default) or IFRAME (embedded in our modal)
 */
public record StartPaymentRequest(String returnTo, String locale, String display) {

    /** The language of the page to come back to: asked for, or the request's own. */
    public static String lang(StartPaymentRequest req, Locale fallback) {
        return ContentLocale.normalize(req != null && req.locale() != null && !req.locale().isBlank()
                ? Locale.forLanguageTag(req.locale()) : fallback);
    }

    public static boolean embedded(StartPaymentRequest req) {
        return req != null && "IFRAME".equalsIgnoreCase(req.display());
    }
}
