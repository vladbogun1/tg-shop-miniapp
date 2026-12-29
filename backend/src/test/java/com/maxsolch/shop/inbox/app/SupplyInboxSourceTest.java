package com.maxsolch.shop.inbox.app;

import com.maxsolch.shop.inbox.app.InboxDtos.Item;
import com.maxsolch.shop.procurement.app.SupplyTasks.SupplyToDo;
import com.maxsolch.shop.procurement.domain.SupplyTask;
import com.maxsolch.shop.procurement.domain.SupplyTask.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class SupplyInboxSourceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T10:00:00Z");

    private static Item row(Kind kind, int count, int lines, String title) {
        return SupplyInboxSource.row(new SupplyToDo(52, title, new SupplyTask(kind, count, "1", NOW.minusSeconds(600), false), lines, lines == 0), NOW);
    }

    @Test
    void aRowSaysWhatToDoAndLeadsToTheSupply() {
        Item it = row(Kind.CHECK, 2, 21, "Заказ мышек");

        assertThat(it.key()).isEqualTo("SUPPLY:52");
        assertThat(it.entityId()).isEqualTo("52");
        assertThat(it.version()).isEqualTo("CHECK:1");
        assertThat(it.title()).isEqualTo("Заказ мышек");
        assertThat(it.subtitle()).isEqualTo("Проверьте: 21 позиция, 2 вопроса");
        assertThat(it.waitMinutes()).isEqualTo(10);
    }

    @Test
    void theWordsOfTheOtherTasks() {
        assertThat(row(Kind.CHECK, 0, 5, " ").title()).isEqualTo("Поставка №52");
        assertThat(row(Kind.CHECK, 0, 5, "x").subtitle()).isEqualTo("Проверьте: 5 позиций, вопросов нет");
        assertThat(row(Kind.CHECK, 0, 0, "x").subtitle()).startsWith("Товары не найдены");
        assertThat(row(Kind.PUT_ASIDE, 11, 5, "x").subtitle()).isEqualTo("Отложено после приёмки: 11 позиций — решите, что с ними делать");
        assertThat(row(Kind.LATE, 0, 5, "x").subtitle()).startsWith("Срок приезда прошёл");
    }
}
