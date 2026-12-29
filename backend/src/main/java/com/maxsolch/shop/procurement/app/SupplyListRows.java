package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.procurement.app.SupplyTasks.SupplyToDo;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyCard;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyCostMark;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyWait;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.Supplier;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.SupplyStep;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplierRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** What the list says about each supply. */
@Component
class SupplyListRows {

    private static final int PICTURES = 3;

    private final SupplyRepository supplies;
    private final SupplyLineRepository lines;
    private final SupplierRepository suppliers;
    private final PreorderBatchRepository batches;
    private final ProcurementCatalog catalog;
    private final SupplyAccess access;
    private final AdminDirectory admins;
    private final SupplyJson json;

    SupplyListRows(SupplyRepository supplies, SupplyLineRepository lines, SupplierRepository suppliers, PreorderBatchRepository batches,
                   ProcurementCatalog catalog, SupplyAccess access, AdminDirectory admins, SupplyJson json) {
        this.supplies = supplies;
        this.lines = lines;
        this.suppliers = suppliers;
        this.batches = batches;
        this.catalog = catalog;
        this.access = access;
        this.admins = admins;
        this.json = json;
    }

    /** What the rows have in common, read once. */
    private record Shelf(Map<Long, List<SupplyLine>> goods, Map<UUID, String> pictures, Map<Long, String> suppliers, Map<Long, String> owners,
                         Map<Long, PreorderBatch> batches, Map<Long, SupplyToDo> tasks, boolean finance) {
    }

    /** In the order of the numbers, the greatest first. */
    List<SupplyCard> of(Collection<Long> ids, Map<Long, SupplyToDo> tasks) {
        if (ids.isEmpty()) {
            return List.of();
        }
        List<Supply> found = supplies.findAllById(ids).stream().sorted((a, b) -> Long.compare(b.getId(), a.getId())).toList();
        Map<Long, List<SupplyLine>> goods = lines.findBySupplyIdIn(ids).stream().filter(l -> l.getState() == SupplyLine.State.ACTIVE)
                .collect(Collectors.groupingBy(SupplyLine::getSupplyId));
        List<UUID> shown = goods.values().stream().flatMap(own -> products(own).stream()).distinct().toList();
        Shelf shelf = new Shelf(goods, catalog.pictures(shown),
                suppliers.findAllById(found.stream().map(Supply::getSupplierId).filter(Objects::nonNull).distinct().toList()).stream()
                        .collect(Collectors.toMap(Supplier::getId, Supplier::getName)),
                found.stream().map(Supply::getOwnerId).filter(Objects::nonNull).distinct()
                        .collect(Collectors.toMap(Function.identity(), o -> admins.displayName(o).orElse(""))),
                batches.findAllById(found.stream().map(Supply::getBatchId).filter(Objects::nonNull).toList()).stream()
                        .collect(Collectors.toMap(PreorderBatch::getId, Function.identity())),
                tasks, access.finance());
        return found.stream().map(s -> row(s, shelf)).toList();
    }

    private SupplyCard row(Supply s, Shelf shelf) {
        SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
        List<SupplyLine> own = shelf.goods.getOrDefault(s.getId(), List.of());
        List<UUID> products = products(own);
        SupplyToDo task = shelf.tasks.get(s.getId());
        return new SupplyCard(String.valueOf(s.getId()), s.getPhase(), s.getTransport(), s.getTitle(),
                s.getSupplierId() == null ? null : shelf.suppliers.get(s.getSupplierId()), s.getPhase().draft() ? SupplyStep.ofDraft(s.getPhase(), d.blockers()) : null,
                task == null ? null : new SupplyWait(task.task().kind(), task.task().count(), task.task().since(), task.task().overdue()),
                s.getPhase().draft() ? d.questions().size() : 0,
                products.stream().map(shelf.pictures::get).filter(Objects::nonNull).limit(PICTURES).toList(),
                products.size() + (int) own.stream().filter(l -> l.product() == null).count(), SupplyQueries.sums(own, shelf.finance),
                s.getBatchId() == null ? null : SupplyDelivery.known(d, shelf.batches.get(s.getBatchId())),
                shelf.finance ? new SupplyCostMark(s.getFreightState(), s.getFreightDue(), s.isFreightClosed()) : null,
                s.getOwnerId() == null ? null : shelf.owners.get(s.getOwnerId()), s.deleted(), s.getCreatedAt(), s.getUpdatedAt());
    }

    private static List<UUID> products(List<SupplyLine> own) {
        return own.stream().map(SupplyLine::product).filter(Objects::nonNull).distinct().toList();
    }
}
