package com.maxsolch.shop.inbox.app;

import com.maxsolch.shop.inbox.app.InboxDtos.Item;
import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** «Внимание» → «Письма не дошли» rows. */
class LetterInboxSourceTest {

    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");
    private static final String ORDER = "0d90c719-e2fd-439c-9b62-a62260d301c1";

    @Test
    void rowOpensTheOrderAndSaysWhy() {
        Item it = LetterInboxSource.row(new Mailer.Undelivered(7, UuidUtil.toBytes(ORDER), "a@gmial.com",
                "550 no such user", NOW.minus(Duration.ofMinutes(30))), NOW);

        assertThat(it.key()).isEqualTo("LETTER:" + ORDER);
        assertThat(it.orderId()).isEqualTo(ORDER);
        assertThat(it.version()).isEqualTo("7");
        assertThat(it.title()).isEqualTo("Заказ #0d90c719");
        assertThat(it.subtitle()).isEqualTo("a@gmial.com · 550 no such user");
        assertThat(it.waitMinutes()).isEqualTo(30);
    }

    @Test
    void aFailureDoesNotTakeTheScreenDown() {
        Mailer mailer = mock(Mailer.class);
        when(mailer.undelivered(anyInt())).thenThrow(new IllegalStateException("db"));
        assertThat(new LetterInboxSource(mailer).items(NOW)).isEqualTo(List.of());
    }
}
