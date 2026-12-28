package com.maxsolch.shop.notification.app;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Quotes of chat messages in bot DMs. All numbers are made up; the IBAN's check digits are computed here. */
class ChatQuoteTest {

    private static final String IBAN = fakeIban();
    private static final String CARD = "4242 4242 4242 4242";
    private static final String TTN = "59 0000 0000 0001";

    private static String fakeIban() {
        String bban = "0000000000000001234567890";
        int rest = new java.math.BigInteger(bban + "301000").mod(java.math.BigInteger.valueOf(97)).intValue();
        return "UA" + String.format("%02d", 98 - rest) + bban;
    }

    private static String quote(String body) {
        return "<blockquote>" + body + "</blockquote>\n";
    }

    @Test
    void paymentDetailsKeepTheirLinesAndCopyWithoutSpaces() {
        assertThat(ChatQuote.html("Картка: " + CARD + "\nIBAN: " + IBAN + "\nЄДРПОУ: 1234567890"))
                .isEqualTo(quote("Картка: <code>4242424242424242</code>\nIBAN: <code>" + IBAN
                        + "</code>\nЄДРПОУ: <code>1234567890</code>"));
        assertThat(ChatQuote.html("ТТН " + TTN + ".")).isEqualTo(quote("ТТН <code>59000000000001</code>."));
    }

    @Test
    void wrongChecksumPhonesLinksAndOrderNumbersStayText() {
        for (String s : new String[] {"4242 4242 4242 4243", IBAN.substring(0, 28) + "7", "0671234567", "+380671234567",
                "https://example.test/59000000000001", "#12345678", "за 5 днів", "2026-12-28 2026-12-30"}) {
            assertThat(ChatQuote.html(s)).isEqualTo(quote(s));
        }
    }

    @Test
    void escapesHtmlAroundNumbers() {
        assertThat(ChatQuote.html("<b>&" + " " + TTN + " <i>")).isEqualTo(quote("&lt;b&gt;&amp; <code>59000000000001</code> &lt;i&gt;"));
    }

    @Test
    void blankGivesNothing() {
        assertThat(ChatQuote.html(null)).isEmpty();
        assertThat(ChatQuote.html(" \n ")).isEmpty();
    }

    @Test
    void longTextIsCutBeforeANumberNotInsideIt() {
        String lead = "я".repeat(ChatQuote.MAX - 10) + " ";
        assertThat(ChatQuote.html(lead + IBAN + " дякую")).isEqualTo(quote(lead + "…"));
        assertThat(ChatQuote.html("я".repeat(ChatQuote.MAX + 1))).isEqualTo(quote("я".repeat(ChatQuote.MAX - 1) + "…"));
        assertThat(ChatQuote.html("я".repeat(ChatQuote.MAX))).isEqualTo(quote("я".repeat(ChatQuote.MAX)));
        assertThat(ChatQuote.html(TTN + " " + "я".repeat(ChatQuote.MAX))).startsWith("<blockquote><code>59000000000001</code> я");
    }

    @Test
    void longTextIsCutBeforeALink() {
        String lead = "я".repeat(ChatQuote.MAX - 10) + " ";
        assertThat(ChatQuote.html(lead + "https://example.test/product/mouse")).isEqualTo(quote(lead + "…"));
        String link = "https://example.test/" + "a".repeat(ChatQuote.MAX);
        assertThat(ChatQuote.html(link)).isEqualTo(quote(link.substring(0, ChatQuote.MAX - 1) + "…"));
    }

    @Test
    void emojiIsNotCutInHalf() {
        String s = ChatQuote.html("я".repeat(ChatQuote.MAX - 2) + "😀😀😀");
        assertThat(s).isEqualTo(quote("я".repeat(ChatQuote.MAX - 2) + "…"));
    }
}
