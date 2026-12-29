package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Match;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.ShopItem;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Outcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The matcher over real document lines with the products a person accepted for them. The data is private and lives
 * outside the repository: {@code SUPPLY_BENCHMARK_DIR} names the folder with {@code offers.tsv} (product id, variant id,
 * title, variant name, archived) and {@code lines.tsv} (title, option, product id, variant id). A wrong automatic choice
 * fails the test; the report goes to {@code match-report.txt} in the same folder.
 */
@EnabledIfEnvironmentVariable(named = "SUPPLY_BENCHMARK_DIR", matches = ".+")
class MatchBenchmarkTest {

    @Test
    void noLineIsMatchedToAnotherProductByItself() throws IOException {
        Path dir = Path.of(System.getenv("SUPPLY_BENCHMARK_DIR"));
        Dictionary dictionary = CatalogMatcherTest.dictionary();
        VariantParser parser = new VariantParser(dictionary);
        CatalogMatcher matcher = new CatalogMatcher(dictionary);
        List<ShopItem> offers = rows(dir.resolve("offers.tsv")).stream().map(r -> new ShopItem(UUID.fromString(r[0]),
                r[1] == null ? null : UUID.fromString(r[1]), parser.offer(r[2], r[3]), "1".equals(r[4]))).toList();
        Map<Outcome, Integer> count = new EnumMap<>(Outcome.class);
        List<String> report = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        int hidden = 0;
        int nowhere = 0;
        int first = 0;
        for (String[] r : rows(dir.resolve("lines.tsv"))) {
            ParsedVariant line = parser.line(r[0], r[1]);
            Match m = matcher.match(line, offers);
            count.merge(m.outcome(), 1, Integer::sum);
            String truth = r[2] + "/" + r[3];
            boolean offered = m.candidates().stream().anyMatch(c -> truth.equals(c.offer().productId() + "/" + c.offer().variantId()));
            hidden += offered ? 0 : 1;
            nowhere += offered || m.near().stream().anyMatch(c -> truth.equals(c.offer().productId() + "/" + c.offer().variantId())) ? 0 : 1;
            first += !m.candidates().isEmpty() && truth.equals(m.candidates().getFirst().offer().productId() + "/" + m.candidates().getFirst().offer().variantId()) ? 1 : 0;
            String row = m.outcome() + (offered ? "" : " (верного нет в списке)") + " | " + r[0] + " | " + r[1] + " | " + line
                    + " | верно " + truth + " | " + m.question() + " " + m.candidates().stream().limit(3).toList();
            report.add(row);
            if (m.outcome() == Outcome.EXACT && !offered) {
                wrong.add(row);
            }
        }
        report.addFirst("всего " + count + ", верный первым: " + first + ", нет среди кандидатов: " + hidden + ", нет и среди похожих: " + nowhere);
        Files.write(dir.resolve("match-report.txt"), report, StandardCharsets.UTF_8);
        assertThat(wrong).isEmpty();
    }

    private static List<String[]> rows(Path file) throws IOException {
        List<String[]> out = new ArrayList<>();
        for (String s : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] c = s.split("\t", -1);
            for (int i = 0; i < c.length; i++) {
                c[i] = "NULL".equals(c[i]) || c[i].isEmpty() ? null : c[i];
            }
            out.add(c);
        }
        return out;
    }
}
