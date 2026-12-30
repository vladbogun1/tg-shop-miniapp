package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Reading.Block;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * «attack shark | R68 HE | black» of one reader and «attack shark R68 HE | black» of another are one text cut in two ways. Only the
 * very same text counts: a word more or less is a difference, and a person is asked about it.
 */
final class SameName {

    private SameName() {
    }

    /** The block with the name and the option cut as in the fullest of the readings that say the same. */
    static Block settled(Block b, List<Block> all) {
        if (b == null || b.kind() != Reading.Kind.ITEM || b.title() == null) {
            return b;
        }
        Block full = all.stream().filter(x -> x != null && x.title() != null && says(x, b))
                .max(Comparator.comparing((Block x) -> !repeats(x)).thenComparingInt(x -> Printed.text(x.title()).length()).thenComparing(x -> -all.indexOf(x))).orElse(b);
        return full == b || Objects.equals(full.title(), b.title()) ? b : new Block(b.kind(), b.raw(), b.box(), full.title(), full.titleRu(), full.variant(), full.variantRu(),
                b.sku(), b.qty(), b.setSize(), b.unitPrice(), b.lineTotal(), b.amount(), b.currency(), b.scope(), b.included(), b.cutTop(), b.cutBottom());
    }

    private static boolean says(Block a, Block b) {
        return texts(a).stream().anyMatch(texts(b)::contains);
    }

    /** «V2.0» and «V20» are two models, though their letters and digits are the same. */
    private static String text(String s) {
        return Printed.option(s) + Printed.codes(s);
    }

    /** «R68 HE Black | Black»: the option has been written into the name as well. */
    private static boolean repeats(Block b) {
        String option = Printed.plain(b.variant());
        return !option.isEmpty() && Printed.plain(b.title()).endsWith(" " + option);
    }

    /** With the brand written apart and without it. */
    private static Set<String> texts(Block b) {
        String name = repeats(b) ? b.title() : b.title() + " " + Objects.toString(b.variant(), "");
        return new java.util.HashSet<>(List.of(text(name), text(Objects.toString(b.sku(), "") + " " + name)));
    }
}
