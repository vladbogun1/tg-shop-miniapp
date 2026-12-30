package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Reading.Block;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.Reading.ReadPage;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * «Після застосування акцій: 12.50$» under the price of goods is what one piece costs, whatever the reader called it: an unclear sum,
 * an old price, a notice. The words say so themselves, and an old price is never below the paid one. The blocks keep their number and
 * their order: the rows are known by them.
 */
public final class Promotion {

    /** The whole phrase and nothing else: «Ви заощадили після застосування акцій: 3$» is no price. The first word may be misread on small pictures. */
    private static final Pattern PHRASE = Pattern.compile("\\P{L}*(?:\\p{L}+\\s+)?(?:застосуван|применени)\\p{L}*\\s+ак\\p{L}+[^\\p{L}\\d−–-]*\\d[\\d\\s.,]*[^\\p{L}\\d]*(?:usd|uah|cny|eur|грн|s)?\\.?",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern WORD = Pattern.compile("(?<!\\p{L})(?!(?:usd|uah|cny|eur|грн)\\b)\\p{L}{2,}", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern IN_VARIANT = Pattern.compile("(?<!\\p{L})(?:п\\p{L}*\\s+)?(?:застосуван|применени)[^;|]*?\\d+(?:[.,]\\d{1,2})?\\s*[$₴€¥]?\\s*[;,/|]?\\s*",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** What a reader may call a price: a delivery, a coupon and a total have sums of their own whatever words stand next to them. */
    private static final Set<Kind> PRICES = EnumSet.of(Kind.STRUCK_PRICE, Kind.UNKNOWN, Kind.SERVICE, Kind.DISCOUNT);

    private Promotion() {
    }

    /** The page with the prices that were paid; the same one when there is nothing to put right. */
    public static ReadPage settled(ReadPage page) {
        if (page == null) {
            return null;
        }
        List<Block> out = new ArrayList<>(page.blocks());
        for (int i = 0; i < out.size(); i++) {
            Block b = out.get(i);
            Long sum = PRICES.contains(b.kind()) ? Printed.money(b.amount()) : null;
            String raw = Objects.toString(b.raw(), "");
            boolean said = PHRASE.matcher(raw).matches();
            boolean bare = b.kind() == Kind.STRUCK_PRICE && !WORD.matcher(raw).find();
            int at = sum == null || !said && !bare ? -1 : owner(out, i);
            Long unit = at < 0 ? null : Printed.money(out.get(at).unitPrice());
            if (said && unit != null && sum.equals(unit)) {
                out.set(i, notice(b));          // the reader has taken it already
                continue;
            }
            if (unit == null || sum <= 0 || sum >= unit || !inside(b, out.get(at)) && (!said || of(out, sum)) && !alone(out)) {
                continue;                       // nothing says whose price it is
            }
            out.set(at, priced(out.get(at), b.amount()));
            out.set(i, notice(b));
        }
        out.replaceAll(b -> b.kind() == Kind.ITEM ? plain(b, page.blocks()) : b);
        return out.equals(page.blocks()) ? page : new ReadPage(page.pageId(), page.visibleItems(), out, page.unread());
    }

    /**
     * The goods without the price that the other reader saw as the old one, next to a lower one: the reader who has only one of the two
     * prices took the wrong one. Nothing is put in its place.
     *
     * @param at where the other reader has these goods, -1 — nowhere
     */
    static Block unlessOld(Block b, int at, List<Block> other) {
        Long unit = Printed.money(b.unitPrice());
        Long paid = at < 0 ? null : Printed.money(other.get(at).unitPrice());
        if (b.kind() != Kind.ITEM || unit == null || paid == null || paid >= unit) {
            return b;
        }
        for (int i = 0; i < other.size(); i++) {
            if (other.get(i).kind() == Kind.STRUCK_PRICE && unit.equals(Printed.money(other.get(i).amount())) && owner(other, i) == at) {
                return priced(b, null);
            }
        }
        return b;
    }

    private static boolean alone(List<Block> blocks) {
        return blocks.stream().filter(b -> b.kind() == Kind.ITEM).count() == 1;
    }

    private static boolean of(List<Block> blocks, Long sum) {
        return blocks.stream().anyMatch(b -> b.kind() == Kind.ITEM && sum.equals(Printed.money(b.unitPrice())));
    }

    /** The goods the sum is printed in, the only goods of the picture, or the last ones that begin above the sum. */
    private static int owner(List<Block> blocks, int sum) {
        int above = -1;
        int only = -1;
        int items = 0;
        List<Integer> around = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i).kind() != Kind.ITEM) {
                continue;
            }
            items++;
            only = i;
            above = starts(blocks.get(i), blocks.get(sum), i < sum) ? i : above;
            if (inside(blocks.get(sum), blocks.get(i))) {
                around.add(i);
            }
        }
        return around.size() == 1 ? around.getFirst() : items == 1 ? only : around.isEmpty() ? above : -1;
    }

    private static boolean starts(Block item, Block sum, boolean before) {
        return item.box() == null || sum.box() == null ? before : item.box().top() <= (sum.box().top() + sum.box().bottom()) / 2;
    }

    private static boolean inside(Block sum, Block item) {
        if (sum.box() == null || item.box() == null) {
            return false;
        }
        int middle = (sum.box().top() + sum.box().bottom()) / 2;
        return middle >= item.box().top() && middle <= item.box().bottom();
    }

    private static Block priced(Block b, String unit) {
        Long old = Printed.money(b.unitPrice());
        Long line = Printed.money(b.lineTotal());
        Integer qty = Printed.count(b.qty());
        boolean ofOld = line != null && (line.equals(old) || qty != null && line == old * qty);
        return with(b, b.variant(), unit, ofOld ? null : b.lineTotal());
    }

    /** The old price is no sum of the line, and the words about the promotion are no part of the chosen option. */
    private static Block plain(Block b, List<Block> page) {
        Long line = Printed.money(b.lineTotal());
        Long unit = Printed.money(b.unitPrice());
        boolean old = line != null && unit != null && line > unit && page.stream()
                .anyMatch(x -> x.kind() == Kind.STRUCK_PRICE && line.equals(Printed.money(x.amount())));
        String variant = b.variant() == null ? null : IN_VARIANT.matcher(b.variant()).replaceAll("").strip();
        return with(b, variant, b.unitPrice(), old && !adds(b, unit, line) ? null : b.lineTotal());
    }

    private static boolean adds(Block b, long unit, long line) {
        Integer qty = Printed.count(b.qty());
        return qty != null && InvoiceMoney.lineAdds(unit, qty, line);
    }

    private static Block with(Block b, String variant, String unit, String line) {
        return new Block(b.kind(), b.raw(), b.box(), b.title(), b.titleRu(), variant, b.variantRu(), b.sku(), b.qty(), b.setSize(), unit, line, b.amount(),
                b.currency(), b.scope(), b.included(), b.cutTop(), b.cutBottom());
    }

    private static Block notice(Block b) {
        return new Block(Kind.SERVICE, b.raw(), b.box(), b.title(), b.titleRu(), b.variant(), b.variantRu(), b.sku(), b.qty(), b.setSize(), b.unitPrice(), b.lineTotal(),
                b.amount(), b.currency(), b.scope(), b.included(), b.cutTop(), b.cutBottom());
    }
}
