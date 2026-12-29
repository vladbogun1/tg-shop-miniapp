package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopCard;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.SupplyTasks.SupplyToDo;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyAddress;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPageView;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyTabs;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyGroup;
import com.maxsolch.shop.procurement.infra.SupplyListStore;
import com.maxsolch.shop.procurement.infra.SupplyLookups;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The list of the supplies and the way to one from an old address. */
@Service
public class SupplyList {

    /**
     * @param group  null — all
     * @param cursor of the previous page
     */
    public record SupplyFilter(String q, SupplyGroup group, Long supplier, String cursor, Integer limit) {

        boolean first() {
            return cursor == null || cursor.isBlank();
        }

        /** The whole list from its beginning. */
        boolean plain() {
            return first() && (group == null || group == SupplyGroup.ALL) && supplier == null && (q == null || q.isBlank());
        }
    }

    private static final int PAGE = 30;
    private static final int PAGE_MOST = 100;

    private final SupplyListStore store;
    private final SupplyListRows rows;
    private final SupplyTasks tasks;
    private final SupplyLookups lookups;
    private final ProcurementCatalog catalog;
    private final Clock clock;

    public SupplyList(SupplyListStore store, SupplyListRows rows, SupplyTasks tasks, SupplyLookups lookups, ProcurementCatalog catalog, Clock clock) {
        this.store = store;
        this.rows = rows;
        this.tasks = tasks;
        this.lookups = lookups;
        this.catalog = catalog;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SupplyPageView page(SupplyFilter f) {
        int limit = f.limit() == null ? PAGE : Math.clamp(f.limit(), 1, PAGE_MOST);
        Map<Long, SupplyToDo> waiting = waiting();
        List<Long> ids = find(f, waiting, limit + 1);
        boolean more = ids.size() > limit;
        List<Long> shown = more ? ids.subList(0, limit) : ids;
        return new SupplyPageView(rows.of(shown, waiting), more ? shown.getLast().toString() : null,
                f.plain() ? rows.of(waiting.keySet(), waiting) : List.of(), f.first() ? tabs(waiting.size()) : null);
    }

    /** All of the filter, page or no page. */
    List<Long> every(SupplyFilter f) {
        return find(f, waiting(), Integer.MAX_VALUE);
    }

    private Map<Long, SupplyToDo> waiting() {
        return tasks.open(clock.instant()).stream().collect(Collectors.toMap(SupplyToDo::id, Function.identity()));
    }

    private List<Long> find(SupplyFilter f, Map<Long, SupplyToDo> waiting, int limit) {
        String text = f.q() == null || f.q().isBlank() ? null : f.q().strip();
        return store.find(new SupplyListStore.Filter(f.group() == null ? SupplyGroup.ALL : f.group(), waiting.keySet(), text, number(text),
                text == null ? List.of() : cards(text), f.supplier(), before(f.cursor()), limit));
    }

    private SupplyTabs tabs(int waiting) {
        SupplyListStore.Counts c = store.counts();
        return new SupplyTabs(c.all(), waiting, c.onTheWay(), c.received(), c.off());
    }

    /** «48» and «№48» are the supply of that number. */
    static Long number(String text) {
        String digits = text == null ? "" : text.replaceFirst("^[№#]\\s*", "");
        return digits.matches("\\d{1,18}") ? Long.valueOf(digits) : null;
    }

    private List<UUID> cards(String text) {
        String low = text.toLowerCase(Locale.ROOT);
        return catalog.all().stream().filter(c -> c.title().toLowerCase(Locale.ROOT).contains(low)).map(ShopCard::id).toList();
    }

    /** Links of the former screens are kept in chats and bookmarks. */
    @Transactional(readOnly = true)
    public SupplyAddress resolve(Long draftId, Long batchId) {
        return lookups.byLegacy(draftId, batchId).map(id -> new SupplyAddress(id.toString()))
                .orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
    }

    static long before(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return Long.MAX_VALUE;
        }
        if (!cursor.matches("\\d{1,18}")) {
            throw new DomainException.BadRequest(SupplyError.BAD_FILTER);
        }
        return Long.parseLong(cursor);
    }
}
