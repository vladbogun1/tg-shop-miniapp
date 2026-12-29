package com.maxsolch.shop.procurement.domain.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Block;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.Reading.ReadPage;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Unread;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * An answer of the AI as a reading. The answer is not trusted: exactly the asked pages, a limited number of blocks and
 * lengths, known kinds. A broken box or a wrong type of one value loses that value, a broken structure the whole answer.
 */
public final class ReadingJson {

    private static final int BLOCKS = 300;
    private static final int LENGTH = 4000;

    /** The answer cannot be used; the message is for the log and the retry, not for a person. */
    public static final class Unusable extends Exception {
        Unusable(String why) {
            super(why);
        }
    }

    private ReadingJson() {
    }

    /** @param pages the list of the pages; null — there is none in the answer */
    public static Reading parse(JsonNode pages, Set<String> asked) throws Unusable {
        if (pages == null || !pages.isArray()) {
            throw new Unusable("no pages");
        }
        List<ReadPage> out = new ArrayList<>();
        Set<String> left = new TreeSet<>(asked);
        for (JsonNode p : pages) {
            String id = string(p.get("pageId"));
            if (id == null || !left.remove(id)) {
                throw new Unusable("page " + id + " was not asked for or is repeated");
            }
            out.add(page(id, p));
        }
        if (!left.isEmpty()) {
            throw new Unusable("pages not read: " + left);
        }
        return new Reading(out);
    }

    private static ReadPage page(String id, JsonNode p) throws Unusable {
        JsonNode blocks = p.get("blocks");
        if (blocks == null || !blocks.isArray() || blocks.size() > BLOCKS) {
            throw new Unusable("blocks of page " + id);
        }
        List<Block> list = new ArrayList<>();
        for (JsonNode b : blocks) {
            list.add(block(b));
        }
        List<Unread> unread = new ArrayList<>();
        if (p.path("unresolved").isArray()) {
            for (JsonNode u : p.get("unresolved")) {
                unread.add(new Unread(box(u.get("bbox")), string(u.get("raw")), string(u.get("reason"))));
            }
        }
        JsonNode n = p.get("visibleItemCount");
        return new ReadPage(id, n != null && n.canConvertToInt() && n.isIntegralNumber() ? n.intValue() : null, list, unread);
    }

    private static Block block(JsonNode b) throws Unusable {
        Kind kind;
        try {
            kind = Kind.valueOf(b.path("kind").asText());
        } catch (IllegalArgumentException e) {
            throw new Unusable("kind " + b.path("kind").asText());
        }
        return new Block(kind, string(b.get("raw")), box(b.get("bbox")), string(b.get("title")), string(b.get("titleRu")),
                string(b.get("variant")), string(b.get("variantRu")), string(b.get("sku")), string(b.get("qty")),
                string(b.get("setSize")), string(b.get("unitPrice")), string(b.get("lineTotal")), string(b.get("amount")),
                string(b.get("currency")), string(b.get("scope")),
                b.path("included").isBoolean() ? b.get("included").booleanValue() : null,
                b.path("cutTop").asBoolean(false), b.path("cutBottom").asBoolean(false));
    }

    private static Box box(JsonNode n) {
        if (n == null || !n.isArray() || n.size() != 4) {
            return null;
        }
        int[] v = new int[4];
        for (int i = 0; i < 4; i++) {
            if (!n.get(i).isNumber()) {
                return null;
            }
            v[i] = n.get(i).intValue();
        }
        boolean inside = v[0] >= 0 && v[1] >= 0 && v[2] <= 1000 && v[3] <= 1000 && v[0] < v[2] && v[1] < v[3];
        return inside ? new Box(v[0], v[1], v[2], v[3]) : null;
    }

    private static String string(JsonNode n) {
        if (n == null || !n.isValueNode() || n.isNull()) {
            return null;
        }
        String s = n.asText().trim();
        return s.isEmpty() ? null : s.substring(0, Math.min(LENGTH, s.length()));
    }
}
