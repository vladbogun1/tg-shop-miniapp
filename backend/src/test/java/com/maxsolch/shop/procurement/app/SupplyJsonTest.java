package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.evidence.ReadingJson;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The shapes the model really answered in on 30.12.2026, with other goods in them. */
class SupplyJsonTest {

    private static final String PAGES = """
            [{"pageId":"p60","visibleItemCount":1,"blocks":[{"kind":"ITEM","raw":"x","bbox":[0,10,900,50],"title":"Cup","qty":"x2"}],"unresolved":[]}]""";
    private static final String SCHEMA = """
            {"type":"object","required":["pages"],"properties":{"pages":{"type":"array","items":{"$ref":"#/$defs/page"}}}}""";

    private final SupplyJson json = new SupplyJson();

    @Test
    void theAnswerIsFoundInWhateverItIsWrappedIn() throws Exception {
        for (String answer : new String[]{"{\"pages\":" + PAGES + "}", "```json\n{\"pages\": " + PAGES + "}\n```", SCHEMA + "\n{\"pages\":" + PAGES + "}",
                "{\"type\":\"object\",\"properties\":{\"pages\":" + PAGES + "}", "{\"pages\":" + PAGES + "}\nHere is the form: " + SCHEMA}) {
            assertThat(json.reading(answer, Set.of("p60")).pages().getFirst().blocks()).as(answer).hasSize(1);
        }
    }

    @Test
    void aFormWithoutAnAnswerACutAnswerAndOtherPagesAreRefused() {
        for (String answer : new String[]{SCHEMA, "", "{\"pages\":" + PAGES.substring(0, 60), "{\"pages\":" + PAGES.replace("p60", "ПРИМЕР") + "}", "{\"pages\":[]}"}) {
            assertThatThrownBy(() -> json.reading(answer, Set.of("p60"))).as(answer).isInstanceOf(ReadingJson.Unusable.class);
        }
    }
}
