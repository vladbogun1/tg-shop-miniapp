package com.maxsolch.shop.inbox.app;

import com.maxsolch.shop.inbox.app.InboxDtos.Item;
import com.maxsolch.shop.inbox.domain.InboxItemType;
import com.maxsolch.shop.inbox.domain.InboxMark;
import com.maxsolch.shop.procurement.app.SupplyTasks;
import com.maxsolch.shop.procurement.app.SupplyTasks.SupplyToDo;
import com.maxsolch.shop.procurement.domain.SupplyTask;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** «Внимание» → «Поставки»: one row per supply with the one thing it waits for; the row leaves when it is done. */
@Component
public class SupplyInboxSource implements InboxExtraSource {

    private final SupplyTasks tasks;

    public SupplyInboxSource(SupplyTasks tasks) {
        this.tasks = tasks;
    }

    @Override
    public List<Item> items(Instant now) {
        return tasks.open(now).stream().map(t -> row(t, now)).toList();
    }

    static Item row(SupplyToDo s, Instant now) {
        String id = String.valueOf(s.id());
        SupplyTask t = s.task();
        return new Item(InboxMark.key(InboxItemType.SUPPLY, id), InboxItemType.SUPPLY.name(), id, t.kind() + ":" + t.stamp(),
                s.title() == null || s.title().isBlank() ? "Поставка №" + id : s.title(), text(s), null, null, t.kind().name(), null, null, null, null,
                null, null, null, t.since(), Math.max(0, Duration.between(t.since(), now).toMinutes()), t.overdue());
    }

    private static String text(SupplyToDo s) {
        int n = s.task().count();
        return switch (s.task().kind()) {
            case UNFINISHED_COUNT -> "Пересчёт коробки не закончен — продолжите или отмените его";
            case PUT_ASIDE -> "Отложено после приёмки: " + n + " " + plural(n, "позиция", "позиции", "позиций") + " — решите, что с ними делать";
            case CHECK -> s.empty() ? "Товары не найдены — перечитайте скрины или добавьте вручную"
                    : "Проверьте: " + s.lines() + " " + plural(s.lines(), "позиция", "позиции", "позиций")
                    + (n == 0 ? ", вопросов нет" : ", " + n + " " + plural(n, "вопрос", "вопроса", "вопросов"));
            case LATE -> "Срок приезда прошёл — примите коробку или уточните срок";
            case FREIGHT_BILL -> "Ждём счёт за доставку — внесите сумму или перенесите дату";
        };
    }

    static String plural(int n, String one, String few, String many) {
        int m100 = Math.abs(n) % 100;
        int m10 = m100 % 10;
        if (m100 >= 11 && m100 <= 14) {
            return many;
        }
        if (m10 == 1) {
            return one;
        }
        return m10 >= 2 && m10 <= 4 ? few : many;
    }
}
