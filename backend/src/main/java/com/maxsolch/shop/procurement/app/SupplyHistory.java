package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyEntry;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyHistoryPage;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyWord;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCorrected;
import com.maxsolch.shop.procurement.domain.SupplyChange.Said;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.TypedLine;
import com.maxsolch.shop.procurement.infra.SupplyEventStore;
import com.maxsolch.shop.procurement.infra.SupplyEventStore.Row;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Who did what with a supply. */
@Service
public class SupplyHistory {

    private static final int PAGE = 50;

    private final SupplyRepository supplies;
    private final SupplyEventStore events;
    private final SupplyAccess access;
    private final AdminDirectory admins;
    private final SupplyJson json;

    public SupplyHistory(SupplyRepository supplies, SupplyEventStore events, SupplyAccess access, AdminDirectory admins, SupplyJson json) {
        this.supplies = supplies;
        this.events = events;
        this.access = access;
        this.admins = admins;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public SupplyHistoryPage page(long id, String cursor) {
        if (!supplies.existsById(id)) {
            throw new DomainException.NotFound(SupplyError.NOT_FOUND);
        }
        List<Row> rows = events.history(id, SupplyList.before(cursor), PAGE + 1);
        boolean more = rows.size() > PAGE;
        List<Row> shown = more ? rows.subList(0, PAGE) : rows;
        boolean finance = access.finance();
        Map<Long, String> names = new HashMap<>();
        return new SupplyHistoryPage(shown.stream().map(r -> entry(r, finance,
                r.actorId() == null ? null : names.computeIfAbsent(r.actorId(), a -> admins.displayName(a).orElse("")))).toList(),
                more ? String.valueOf(shown.getLast().id()) : null);
    }

    private SupplyEntry entry(Row r, boolean finance, String by) {
        SupplyChange c = json.read(r.after(), SupplyChange.class);
        return new SupplyEntry(String.valueOf(r.id()), r.version(), r.type(), by, r.at(), hidden(c, finance) ? null : r.reason(), c.note(),
                c.said().stream().map(x -> word(x, finance)).toList(), names(c.lines().stream().map(SupplyChange.Typed::after).toList()),
                names(c.lines().stream().map(SupplyChange.Typed::before).toList()), c.reversible() && (finance || !c.money()), finance ? c.costs() : null, corrected(c, finance));
    }

    private static List<String> names(List<TypedLine> all) {
        return all.stream().filter(Objects::nonNull).map(t -> t.variant() == null ? t.title() : t.title() + " · " + t.variant()).toList();
    }

    private static SupplyWord word(Said x, boolean finance) {
        boolean hidden = x.field().money() && !finance;
        return new SupplyWord(x.scope(), x.field(), hidden ? null : value(x.before()), hidden ? null : value(x.after()), hidden);
    }

    private static String value(Fact f) {
        return f == null ? null : f.value();
    }

    /** Why the money was changed tells about the money. */
    private static boolean hidden(SupplyChange c, boolean finance) {
        return !finance && (c.costs() != null || c.correction() != null && c.correction().withoutMoney() == null);
    }

    private static SupplyCorrected corrected(SupplyChange c, boolean finance) {
        return c.correction() == null || finance ? c.correction() : c.correction().withoutMoney();
    }
}
