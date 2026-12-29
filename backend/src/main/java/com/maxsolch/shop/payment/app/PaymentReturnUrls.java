package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.payment.infra.PaymentProperties;
import com.maxsolch.shop.platform.i18n.AppLocale;
import com.maxsolch.shop.platform.util.UuidUtil;

/** The addresses given to monobank with an invoice: where the browser returns after paying, where the webhook goes. */
final class PaymentReturnUrls {

    private final PaymentProperties props;

    PaymentReturnUrls(PaymentProperties props) {
        this.props = props;
    }

    /**
     * Where monobank sends the browser after paying. Embedded (iframe): a tiny page that only tells
     * the parent window "done" (postMessage) — the parent polls our API for the real status.
     */
    String redirectUrl(Order order, OnlinePaymentService.ReturnTo returnTo, String locale, boolean embedded) {
        String id = UuidUtil.toString(order.getId());
        String lang = locale == null || locale.isBlank() ? AppLocale.DEFAULT.code() : locale;
        String prefix = AppLocale.DEFAULT.code().equals(lang) ? "" : "/" + lang;
        String embed = embedded ? "&embedded=1" : "";
        if (returnTo == OnlinePaymentService.ReturnTo.MINIAPP) {
            // Opened from the Mini App in a browser: a small page that sends them back to Telegram.
            return trimSlash(props.getWebappBaseUrl()) + "/pay-return?order=" + id + "&lang=" + lang + embed;
        }
        if (embedded) {
            return trimSlash(props.getSite().getBaseUrl()) + prefix + "/pay-return?order=" + id + embed
                    + (order.isGuest() ? "&guest=1" : "");
        }
        return trimSlash(props.getSite().getBaseUrl()) + prefix + (order.isGuest() ? "/o/" : "/account/orders/") + id
                + "?payment=return";
    }

    /** Every cashier but the first has its own address: the signature is checked with that merchant's key. */
    String webhookUrl(Cashiers.Cashier cashier) {
        String configured = props.getPayment().getMonobank().getWebhookUrl();
        String url = configured != null && !configured.isBlank() ? configured
                : trimSlash(props.getSite().getBaseUrl()) + "/api/payments/mono/webhook";
        return cashier.first() ? url : trimSlash(url) + "/" + cashier.id();
    }

    private static String trimSlash(String s) {
        if (s == null) {
            return "";
        }
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }
}
