package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.reading.PageStrips.Strip;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound.Kind;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * What the readers are told. The two prompts differ in their words and in the order of the answer on purpose; neither
 * says what is expected to be found: not the catalog, not the total, not the other reading.
 */
@Component
class ReadingPrompts {

    static final String VERSION_A = "supply-read-a-1";
    static final String VERSION_B = "supply-read-b-1";
    private static final String FRAGMENT =
            "Прочитай только предоставленный увеличенный фрагмент. Не восстанавливай содержимое за его границами.\n\n";

    private final String a = load(VERSION_A);
    private final String b = load(VERSION_B);

    String version(Kind kind) {
        return kind == Kind.A ? VERSION_A : VERSION_B;
    }

    String of(Kind kind, List<Strip> pages) {
        StringBuilder s = new StringBuilder(kind == Kind.T ? FRAGMENT : "").append(kind == Kind.A ? a : b).append("\nИзображения по порядку, их pageId:\n");
        for (int i = 0; i < pages.size(); i++) {
            s.append(i + 1).append(". ").append(pages.get(i).pageId()).append('\n');
        }
        return s.toString();
    }

    private static String load(String name) {
        try {
            return new ClassPathResource("procurement/" + name + ".txt").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
