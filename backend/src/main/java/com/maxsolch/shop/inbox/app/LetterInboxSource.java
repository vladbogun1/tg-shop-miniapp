package com.maxsolch.shop.inbox.app;

import com.maxsolch.shop.inbox.app.InboxDtos.Item;
import com.maxsolch.shop.inbox.domain.InboxItemType;
import com.maxsolch.shop.inbox.domain.InboxMark;
import com.maxsolch.shop.mail.app.Mailer;
import com.maxsolch.shop.platform.util.UuidUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * «Внимание» → «Письма не дошли»: one row per order whose newest letter was given up. Letters are the only way to
 * reach a customer without Telegram; the row leaves once another letter about the order is queued.
 */
@Slf4j
@Component
public class LetterInboxSource implements InboxExtraSource {

    private static final int LIMIT = 100;

    private final Mailer mailer;

    public LetterInboxSource(Mailer mailer) {
        this.mailer = mailer;
    }

    @Override
    public List<Item> items(Instant now) {
        try {
            return mailer.undelivered(LIMIT).stream().map(u -> row(u, now)).toList();
        } catch (RuntimeException e) {
            log.warn("Undelivered letter rows failed: {}", e.getMessage());
            return List.of();
        }
    }

    static Item row(Mailer.Undelivered u, Instant now) {
        String id = UuidUtil.toString(u.refId());
        String shortId = InboxRules.shortId(id);
        long wait = Math.max(0, Duration.between(u.at(), now).toMinutes());
        String why = u.error() == null || u.error().isBlank() ? "" : " · " + u.error();
        return new Item(InboxMark.key(InboxItemType.LETTER, id), InboxItemType.LETTER.name(), id,
                String.valueOf(u.id()), "Заказ #" + shortId, u.recipient() + why, id, shortId,
                null, null, null, null, null, null, null, null, u.at(), wait, true);
    }
}
