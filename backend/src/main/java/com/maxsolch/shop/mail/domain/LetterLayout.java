package com.maxsolch.shop.mail.domain;

import com.maxsolch.shop.platform.util.Texts;

/**
 * The look of every letter of the shop: a dark header with the logo, the text on a white card, one orange button, the
 * footer. Tables and inline styles only: mail programs drop everything else.
 */
public final class LetterLayout {

    private static final String FONT = "font-family:Arial,Helvetica,sans-serif;";

    private LetterLayout() {
    }

    /**
     * @param lang    language of the text ({@code uk}, {@code ru}, {@code en})
     * @param siteUrl public address of the site, without a slash at the end
     * @param html    the text: simple HTML of the bot messages (b, i, code, a, blockquote), lines split with {@code \n}
     * @param button  label of the button, null = no button
     * @param url     where the button leads
     * @param footer  plain text under the card, lines split with {@code \n}
     */
    public record Content(String lang, String siteUrl, String subject, String html, String button, String url,
                          String footer) {
    }

    public static Letter letter(String to, Content c) {
        return new Letter(to, c.subject(), html(c), text(c));
    }

    private static String html(Content c) {
        String site = attr(c.siteUrl());
        return "<!DOCTYPE html><html lang=\"" + attr(c.lang()) + "\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<meta name=\"color-scheme\" content=\"light\"><title>" + Texts.escHtml(c.subject()) + "</title></head>"
                + "<body style=\"margin:0;padding:0;background:#f1f1f3;\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#f1f1f3;\">"
                + "<tr><td align=\"center\" style=\"padding:24px 12px;\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:560px;\">"
                + "<tr><td style=\"background:#0e0e10;border-radius:16px 16px 0 0;padding:20px 28px;\">"
                + "<a href=\"" + site + "\" style=\"text-decoration:none;color:#ffffff;" + FONT
                + "font-size:22px;font-weight:bold;\"><img src=\"" + site + "/logo.png\" width=\"36\" height=\"36\" alt=\"\" "
                + "style=\"vertical-align:middle;border:0;margin-right:10px;\">Chi<span style=\"color:#ff6600;\">Setup</span></a>"
                + "</td></tr><tr><td style=\"background:#ffffff;border-radius:0 0 16px 16px;padding:28px;" + FONT
                + "font-size:16px;line-height:1.55;color:#1a1a1a;\">" + body(c.html()) + button(c) + "</td></tr>"
                + "<tr><td style=\"padding:18px 28px;" + FONT + "font-size:13px;line-height:1.5;color:#6b6b73;\">"
                + Texts.escHtml(c.footer()).replace("\n", "<br>") + "</td></tr></table></td></tr></table></body></html>";
    }

    private static String body(String html) {
        return html.strip()
                .replace("<blockquote>", "<div style=\"border-left:3px solid #ff6600;padding:4px 0 4px 14px;margin:10px 0;"
                        + "color:#3a3a40;\">")
                .replace("</blockquote>", "</div>")
                .replace("<code>", "<span style=\"font-family:Consolas,Menlo,monospace;background:#f1f1f3;"
                        + "border-radius:4px;padding:1px 6px;\">")
                .replace("</code>", "</span>")
                .replace("\n", "<br>");
    }

    private static String button(Content c) {
        if (c.button() == null || c.url() == null) {
            return "";
        }
        return "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-top:24px;\"><tr>"
                + "<td style=\"background:#ff6600;border-radius:12px;\"><a href=\"" + attr(c.url())
                + "\" style=\"display:inline-block;padding:14px 26px;" + FONT
                + "font-size:16px;font-weight:bold;color:#0e0e10;text-decoration:none;\">" + Texts.escHtml(c.button())
                + "</a></td></tr></table>";
    }

    private static String text(Content c) {
        String body = c.html().strip()
                .replaceAll("<a href=\"([^\"]*)\">([^<]*)</a>", "$2: $1")
                .replaceAll("<[^>]+>", "")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&");
        String link = c.button() == null || c.url() == null ? "" : "\n\n" + c.button() + ":\n" + c.url();
        return body + link + "\n\n--\n" + c.footer() + "\n";
    }

    private static String attr(String s) {
        return s == null ? "" : Texts.escHtml(s).replace("\"", "&quot;");
    }
}
