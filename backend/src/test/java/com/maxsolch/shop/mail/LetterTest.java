package com.maxsolch.shop.mail;

import com.maxsolch.shop.mail.domain.Letter;
import com.maxsolch.shop.mail.domain.LetterLayout;
import com.maxsolch.shop.mail.domain.QueuedLetter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class LetterTest {

    @Test
    void addressIsTrimmedAndLowerCased() {
        assertThat(Letter.address("  Ivan.Petrenko+shop@Gmail.COM ")).isEqualTo("ivan.petrenko+shop@gmail.com");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ivan", "ivan@", "@gmail.com", "ivan@gmail", "a b@gmail.com", "a@b.com\nBcc: x@y.com",
            "a@b.com,c@d.com", ".a@b.com", "a..b@c.com", "a@-b.com", "іван@gmail.com"})
    void notAnAddress(String raw) {
        assertThat(Letter.address(raw)).isNull();
    }

    @Test
    void maskKeepsOnlyTheFirstLetterAndTheDomain() {
        assertThat(Letter.mask("ivan@gmail.com")).isEqualTo("i***@gmail.com");
    }

    @Test
    void letterHasTheTextTheButtonAndThePlainVersion() {
        Letter l = LetterLayout.letter("a@b.com", new LetterLayout.Content("uk", "https://shop.test", "Замовлення <1>",
                "✅ <b>Готово</b>\nТТН: <code>204</code> A &amp; B\n<a href=\"https://np.test/204\">Відстежити</a>",
                "Відкрити", "https://shop.test/o/1#t&x", "ChiSetup"));

        assertThat(l.html()).contains("<b>Готово</b><br>", "Замовлення &lt;1&gt;",
                "href=\"https://shop.test/o/1#t&amp;x\"", "https://shop.test/logo.png").doesNotContain("<code>");
        assertThat(l.text()).startsWith("✅ Готово\nТТН: 204 A & B\nВідстежити: https://np.test/204")
                .contains("Відкрити:\nhttps://shop.test/o/1#t&x").doesNotContain("<");
    }

    @Test
    void fiveRetriesThenGiveUp() {
        assertThat(new QueuedLetter(1, "K", null, null, 4).lastAttempt()).isFalse();
        assertThat(new QueuedLetter(1, "K", null, null, 4).pause()).hasHours(6);
        assertThat(new QueuedLetter(1, "K", null, null, 5).lastAttempt()).isTrue();
    }
}
