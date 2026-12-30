package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Reading.Kind;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Hole;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A page of goods in a shop («Додати в кошик», no total, no order number) sent together with the order, to show the full name. Nothing
 * was bought there: one place to ask about, not a line at the price of the shop window.
 */
final class ShopPage {

    static final String REASON = "SHOP_PAGE";
    private static final Set<Kind> ORDER = EnumSet.of(Kind.ORDER_NO, Kind.TOTAL, Kind.SUBTOTAL, Kind.ITEM_COUNT);
    /** Not the Chinese words: Taobao prints them under the goods of an order too. */
    private static final Pattern BUY = Pattern.compile("(додати|добавить) (в|до|у) (кошик|корзин)|add to cart", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private ShopPage() {
    }

    static List<ReconciledPage> asked(List<ReconciledPage> pages) {
        // the only pictures there are: a person sent them as the order
        return pages.stream().allMatch(ShopPage::is) ? pages : pages.stream().map(p -> is(p) ? place(p) : p).toList();
    }

    private static boolean is(ReconciledPage p) {
        return p.rows().stream().anyMatch(r -> BUY.matcher(Objects.toString(r.raw(), "")).find())
                && p.rows().stream().noneMatch(r -> ORDER.contains(r.kind())) && p.rows().stream().filter(Row::item).count() <= 1;
    }

    private static ReconciledPage place(ReconciledPage p) {
        Row goods = p.rows().stream().filter(Row::item).findFirst().orElse(p.rows().getFirst());
        return new ReconciledPage(p.pageId(), List.of(), List.of(new Hole(p.pageId(), goods.box(), goods.raw(), REASON)));
    }
}
