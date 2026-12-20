package com.maxsolch.shop.marketplace.infra.rozetka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.marketplace.domain.RozetkaGateway;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** Rozetka answers (shapes as of 20.12.2026) into the port's records; buyer fields are ignored. */
class RozetkaParsingTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void ordersWithPurchasesMoneyAndKyivTimes() throws Exception {
        JsonNode content = mapper.readTree("""
                {"orders":[{"id":916337667,"market_id":1,"created":"2026-12-20 16:23:33","changed":"2026-12-20 16:24:29",
                  "amount":"28899.00","amount_with_discount":"28799.50","status":26,"status_group":1,
                  "user_phone":"380000000000","user_title":{"full_name":"X"},
                  "purchases":[{"id":5,"item_id":631765073,"item_name":"Миша","quantity":2,"price":"14449.75"}]}],
                 "_meta":{"totalCount":41,"pageCount":3,"currentPage":1}}
                """);

        RozetkaGateway.Chunk<RozetkaGateway.Order> page = RozetkaParsing.orders(content);

        assertThat(page.pageCount()).isEqualTo(3);
        RozetkaGateway.Order o = page.rows().get(0);
        assertThat(o.id()).isEqualTo(916337667L);
        assertThat(o.totalMinor()).isEqualTo(2_879_950L);
        assertThat(o.status()).isEqualTo(26);
        assertThat(o.statusGroup()).isEqualTo(1);
        assertThat(o.created()).isEqualTo(LocalDateTime.of(2026, 12, 20, 16, 23, 33));
        assertThat(o.purchases()).singleElement().satisfies(p -> {
            assertThat(p.itemId()).isEqualTo(631765073L);
            assertThat(p.quantity()).isEqualTo(2);
            assertThat(p.priceMinor()).isEqualTo(1_444_975L);
        });
    }

    @Test
    void itemsPreferTheUkrainianName() throws Exception {
        JsonNode content = mapper.readTree("""
                {"items":[{"id":646313627,"name":"Мышь","name_ua":"Миша","article":"A1","price":"699.00",
                  "stock_quantity":3,"url":"https://rozetka.com.ua/x","photo_preview":"https://img/x.jpg"}],
                 "_meta":{"pageCount":7}}
                """);

        RozetkaGateway.Item i = RozetkaParsing.items(content).rows().get(0);

        assertThat(i.name()).isEqualTo("Миша");
        assertThat(i.priceMinor()).isEqualTo(69_900L);
        assertThat(i.stock()).isEqualTo(3);
    }

    @Test
    void errorsAndBadValues() throws Exception {
        assertThat(RozetkaParsing.errorText(mapper.readTree(
                "{\"message\":\"incorrect_access_token\",\"code\":1020,\"description\":\"Token is invalid\"}")))
                .isEqualTo("incorrect_access_token: Token is invalid");
        assertThat(RozetkaParsing.tokenError("incorrect_access_token")).isTrue();
        assertThat(RozetkaParsing.tokenError("wrong password")).isFalse();
        assertThat(RozetkaParsing.minor(mapper.readTree("\"abc\""))).isZero();
        assertThat(RozetkaParsing.time(mapper.readTree("\"20.12.2026\""))).isNull();
        // a row without an id is skipped, never journalled as #0
        assertThat(RozetkaParsing.orders(mapper.readTree("{\"orders\":[{\"status\":1},{\"id\":0}]}")).rows()).isEmpty();
        assertThat(RozetkaParsing.items(mapper.readTree("{\"items\":[{\"name\":\"x\"}]}")).rows()).isEmpty();
    }
}
