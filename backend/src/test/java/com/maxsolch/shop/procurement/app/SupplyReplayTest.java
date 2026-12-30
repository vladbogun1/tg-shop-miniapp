package com.maxsolch.shop.procurement.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.procurement.domain.evidence.Dictionary;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.InvoiceMoney;
import com.maxsolch.shop.procurement.domain.evidence.OcrPage;
import com.maxsolch.shop.procurement.domain.evidence.Question;
import com.maxsolch.shop.procurement.domain.evidence.Review;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Document;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Line;
import com.maxsolch.shop.procurement.domain.reading.PageStrips;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound;
import com.maxsolch.shop.procurement.domain.reading.Readings;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real answers of the AI, kept outside of the repository, reviewed again by the present code and compared with what a person saw on
 * the same pictures. {@code SUPPLY_REPLAY} is the folder with {@code readings/*.json} and {@code truth.json}; without it nothing runs.
 * A mistake somebody is asked about is work for a person; a mistake nobody is told about must not happen.
 */
@EnabledIfEnvironmentVariable(named = "SUPPLY_REPLAY", matches = ".+")
class SupplyReplayTest {

    private static final Set<Field> OF_ORDER = EnumSet.of(Field.TOTAL, Field.CURRENCY, Field.HOLE, Field.REPEAT, Field.BELONGS);

    private final ObjectMapper mapper = new ObjectMapper();
    private final SupplyJson json = new SupplyJson();
    private final StringBuilder out = new StringBuilder();
    private int right;
    private int all;

    @Test
    void nothingIsWrongInSilence() throws IOException {
        Path home = Path.of(System.getenv("SUPPLY_REPLAY"));
        JsonNode truth = mapper.readTree(home.resolve("truth.json").toFile());
        File[] files = home.resolve("readings").toFile().listFiles((d, n) -> n.endsWith(".json"));
        Arrays.sort(files, Comparator.comparingInt(f -> Integer.parseInt(f.getName().replace(".json", ""))));
        List<String> silent = new ArrayList<>();
        for (File f : files) {
            JsonNode kept = mapper.readTree(f);
            ReviewResult r = review(kept);
            if (r != null) {
                silent.addAll(compare(f.getName().replace(".json", "") + " [" + kept.get("set").asText() + "]" + (kept.get("full").asBoolean() ? "" : " ОБОРВАНО"),
                        r, truth.get(kept.get("set").asText())));
            }
        }
        out.append("ВЕРНО ").append(right).append(" из ").append(all).append(", МОЛЧА НЕВЕРНО ").append(silent.size()).append('\n');
        Files.writeString(home.resolve("result.txt"), out, StandardCharsets.UTF_8);
        assertThat(silent).isEmpty();
    }

    private ReviewResult review(JsonNode kept) throws IOException {
        ReadingRound round = json.read(kept.get("readings").toString(), Readings.class).latest();
        if (round == null || round.blank()) {
            return null;
        }
        Dictionary dictionary;
        try (InputStream in = getClass().getResourceAsStream("/procurement/evidence/dictionary-1.txt")) {
            dictionary = Dictionary.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        }
        return new Review(dictionary).evaluate(new ReviewInput(round.pages(), round.closer(),
                PageStrips.overlaps(json.read(kept.get("manifest").toString(), SupplyPages.class)), List.of(), Facts.NONE,
                Map.of("USD", new BigDecimal("45"), "CNY", new BigDecimal("6")), List.of(), Map.of(), Map.of(), Map.of(), Set.of(), OcrPage.Abilities.NONE,
                LocalDate.of(2026, 12, 30)));
    }

    private List<String> compare(String name, ReviewResult r, JsonNode truth) {
        List<String> miss = new ArrayList<>();
        truth.forEach(o -> o.get("lines").forEach(l -> miss.add(o.get("cur").asText() + " " + l.get(0).asText() + " × " + l.get(1).asText())));
        List<String> wrong = new ArrayList<>();
        List<String> silent = new ArrayList<>();
        for (Document d : r.documents()) {
            Set<String> pages = d.lines().stream().flatMap(l -> l.places().stream()).map(Question.Place::pageId).collect(Collectors.toSet());
            boolean asked = r.questions().stream().anyMatch(q -> OF_ORDER.contains(q.field())
                    // «no total on the picture» warns of no wrong price
                    && (q.field() != Field.TOTAL || d.money().total() == InvoiceMoney.Total.DIFFERENT)
                    && (q.scope().equals(d.key()) || q.places().stream().anyMatch(p -> pages.contains(p.pageId()))));
            for (Line l : d.lines()) {
                String s = d.currency() + " " + l.qty() + " × " + l.unitMinor();
                if (!miss.remove(s)) {
                    boolean said = asked || r.questions().stream().anyMatch(q -> q.scope().equals(l.key()) && (q.field() == Field.QTY || q.field() == Field.UNIT));
                    wrong.add((said ? "спросит: " : "МОЛЧА: ") + s + " «" + l.title() + " / " + l.variant() + "»");
                    if (!said) {
                        silent.add(name + " " + s);
                    }
                }
            }
        }
        if (!miss.isEmpty() && wrong.isEmpty() && r.questions().stream().noneMatch(q -> OF_ORDER.contains(q.field()))) {
            silent.add(name + " потеряно " + miss);
        }
        all++;
        boolean good = miss.isEmpty() && wrong.isEmpty();
        right += good ? 1 : 0;
        out.append(good ? "ВЕРНО  " : "ОШИБКА ").append(name).append(" заказов ").append(r.documents().size()).append('/').append(truth.size()).append(' ')
                .append(r.documents().stream().map(d -> d.currency() + " " + d.totalMinor() + " " + d.money().total()).toList()).append('\n');
        wrong.forEach(w -> out.append("    ").append(w).append('\n'));
        miss.forEach(m -> out.append("    нет: ").append(m).append('\n'));
        out.append("    вопросы: ").append(r.questions().stream().filter(q -> q.field() != Field.FREIGHT && q.field() != Field.PRODUCT)
                .map(q -> q.field() + "/" + q.reason()).toList()).append('\n');
        return silent;
    }
}
