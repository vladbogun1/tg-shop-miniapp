package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopCard;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopVariant;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.util.Csv;
import com.maxsolch.shop.platform.util.Money;
import com.maxsolch.shop.procurement.app.SupplyList.SupplyFilter;
import com.maxsolch.shop.procurement.domain.Supplier;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.SupplierRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The supplies of the list as a table: a row for each line of goods. What we pay is there only with the finance right. */
@Service
public class SupplyExport {

    private static final List<Object> HEADER = List.of("Поставка", "Название", "Поставщик", "Состояние", "Создана", "Товар", "Исполнение",
            "Заказано", "Получено", "Не приедет");
    private static final List<Object> MONEY = List.of("Закупка за штуку, ₴", "Закупка всего, ₴");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final SupplyList list;
    private final SupplyRepository supplies;
    private final SupplyLineRepository lines;
    private final SupplierRepository suppliers;
    private final ProcurementCatalog catalog;
    private final SupplyAccess access;
    private final ShopZone zone;

    public SupplyExport(SupplyList list, SupplyRepository supplies, SupplyLineRepository lines, SupplierRepository suppliers,
                        ProcurementCatalog catalog, SupplyAccess access, ShopZone zone) {
        this.list = list;
        this.supplies = supplies;
        this.lines = lines;
        this.suppliers = suppliers;
        this.catalog = catalog;
        this.access = access;
        this.zone = zone;
    }

    @Transactional(readOnly = true)
    public String csv(SupplyFilter filter) {
        List<Long> ids = list.every(filter);
        boolean finance = access.finance();
        List<Supply> found = supplies.findAllById(ids).stream().sorted(Comparator.comparing(Supply::getId).reversed()).toList();
        Map<Long, List<SupplyLine>> goods = lines.findBySupplyIdIn(ids).stream().filter(l -> l.getState() == SupplyLine.State.ACTIVE)
                .sorted(Comparator.comparing(SupplyLine::getDocumentId).thenComparing(SupplyLine::getPositionNo).thenComparing(SupplyLine::getId))
                .collect(Collectors.groupingBy(SupplyLine::getSupplyId));
        Map<Long, String> sellers = suppliers.findAllById(found.stream().map(Supply::getSupplierId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(Supplier::getId, Supplier::getName));
        Map<UUID, ShopCard> cards = catalog.all().stream().collect(Collectors.toMap(ShopCard::id, Function.identity()));

        Csv table = new Csv();
        table.row(joined(HEADER, finance ? MONEY : List.of()).toArray());
        for (Supply s : found) {
            List<Object> head = new ArrayList<>();
            head.add(s.getId());
            head.add(s.getTitle());
            head.add(s.getSupplierId() == null ? "" : sellers.get(s.getSupplierId()));
            head.add(state(s));
            head.add(s.getCreatedAt().atZone(zone.zone()).format(DAY));
            List<SupplyLine> own = goods.getOrDefault(s.getId(), List.of());
            if (own.isEmpty()) {
                table.row(head.toArray());
            }
            own.forEach(l -> table.row(joined(joined(head, goods(l, cards)), finance ? money(l) : List.of()).toArray()));
        }
        return table.toString();
    }

    private static List<Object> goods(SupplyLine l, Map<UUID, ShopCard> cards) {
        ShopCard card = l.product() == null ? null : cards.get(l.product());
        String title = card != null ? card.title() : first(l.getTitleRu(), l.getTitleOriginal());
        String variant = card == null ? first(l.getVariantRu(), l.getVariantOriginal())
                : card.variants().stream().filter(v -> v.id().equals(l.variant())).map(ShopVariant::name).findFirst().orElse("");
        return List.of(title, variant, l.getQtyOrdered() == null ? "" : l.getQtyOrdered(), l.getQtyReceived(), l.getQtyClosed());
    }

    private static List<Object> money(SupplyLine l) {
        Long all = l.getNetUahMinor();
        boolean each = all != null && l.getQtyOrdered() != null && l.getQtyOrdered() > 0;
        return List.of(each ? hryvnias(Money.quotient(all, l.getQtyOrdered())) : "", all == null ? "" : hryvnias(all));
    }

    /** With a comma: Excel here takes «12.50» for a date. */
    private static String hryvnias(long minor) {
        return BigDecimal.valueOf(minor, 2).toPlainString().replace('.', ',');
    }

    private static String state(Supply s) {
        if (s.deleted()) {
            return "Удалена";
        }
        return switch (s.getPhase()) {
            case READING -> "Читаем скрины";
            case REVIEW -> "Сверка заказа";
            case FIXED -> "Ждём товар";
            case PARTIAL -> "Получена частично";
            case RECEIVED -> "Получена";
            case CANCELLED -> "Отменена";
            case MERGED -> "Объединена с другой";
        };
    }

    private static String first(String a, String b) {
        return a != null && !a.isBlank() ? a : Objects.requireNonNullElse(b, "");
    }

    private static List<Object> joined(List<Object> a, List<Object> b) {
        List<Object> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }
}
