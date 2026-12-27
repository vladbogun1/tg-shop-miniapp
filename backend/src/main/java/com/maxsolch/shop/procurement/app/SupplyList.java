package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopCard;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyAddress;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyCard;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPageView;
import com.maxsolch.shop.procurement.domain.Supplier;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.SupplyStep;
import com.maxsolch.shop.procurement.infra.SupplierRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyListStore;
import com.maxsolch.shop.procurement.infra.SupplyLookups;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/** The list of the supplies and the way to one from an old address. */
@Service
public class SupplyList {

    /** @param cursor of the previous page */
    public record SupplyFilter(String q, List<Supply.Phase> phase, Long supplier, boolean deleted, String cursor, Integer limit) {
    }

    private static final int PAGE = 30;
    private static final int PAGE_MOST = 100;

    private final SupplyListStore store;
    private final SupplyRepository supplies;
    private final SupplyLineRepository lines;
    private final SupplierRepository suppliers;
    private final SupplyLookups lookups;
    private final SupplyAccess access;
    private final AdminDirectory admins;
    private final SupplyJson json;
    private final ProcurementCatalog catalog;

    public SupplyList(SupplyListStore store, SupplyRepository supplies, SupplyLineRepository lines, SupplierRepository suppliers, SupplyLookups lookups,
                      SupplyAccess access, AdminDirectory admins, SupplyJson json, ProcurementCatalog catalog) {
        this.store = store;
        this.supplies = supplies;
        this.lines = lines;
        this.suppliers = suppliers;
        this.lookups = lookups;
        this.access = access;
        this.admins = admins;
        this.json = json;
        this.catalog = catalog;
    }

    @Transactional(readOnly = true)
    public SupplyPageView page(SupplyFilter f) {
        int limit = f.limit() == null ? PAGE : Math.clamp(f.limit(), 1, PAGE_MOST);
        String text = f.q() == null || f.q().isBlank() ? null : f.q().strip();
        List<Long> ids = store.find(new SupplyListStore.Filter(text, text == null ? List.of() : cards(text),
                f.phase() == null ? List.of() : f.phase().stream().map(Enum::name).toList(), f.supplier(), f.deleted(), before(f.cursor()), limit + 1));
        boolean more = ids.size() > limit;
        List<Long> shown = more ? ids.subList(0, limit) : ids;
        Map<Long, List<SupplyLine>> goods = lines.findBySupplyIdIn(shown).stream().collect(Collectors.groupingBy(SupplyLine::getSupplyId));
        List<Supply> found = supplies.findAllById(shown).stream().sorted((a, b) -> Long.compare(b.getId(), a.getId())).toList();
        Map<Long, String> names = suppliers.findAllById(found.stream().map(Supply::getSupplierId).filter(Objects::nonNull).toList()).stream()
                .collect(Collectors.toMap(Supplier::getId, Supplier::getName));
        Map<Long, String> owners = found.stream().map(Supply::getOwnerId).filter(Objects::nonNull).distinct()
                .collect(Collectors.toMap(o -> o, o -> admins.displayName(o).orElse("")));
        boolean finance = access.finance();
        return new SupplyPageView(found.stream().map(s -> new SupplyCard(String.valueOf(s.getId()), s.getPhase(), s.getTransport(), s.getTitle(),
                s.getSupplierId() == null ? null : names.get(s.getSupplierId()),
                SupplyStep.of(s.getPhase(), json.read(s.getDetails(), SupplyDetails.class).blockers()),
                SupplyQueries.sums(goods.getOrDefault(s.getId(), List.of()), finance), s.getOwnerId() == null ? null : owners.get(s.getOwnerId()),
                s.deleted(), s.getCreatedAt(), s.getUpdatedAt())).toList(), more ? shown.getLast().toString() : null);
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
