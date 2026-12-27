package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.jobs.DbLocks;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.domain.Supplier;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.infra.SupplierRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Who the shop buys from. The name is how an order finds its supplier, so there are no two of the same name. */
@Service
public class SupplySuppliers {

    private static final String LOCK = "procurement:suppliers";
    private static final int NAME_MAX = 255;
    private static final int NOTE_MAX = 1000;

    /** @param stamp of what is shown: sent back with a change */
    public record SupplierCard(String id, String name, String note, boolean archived, String stamp) {
    }

    /** null — leave as it is. @param expectedStamp what the person saw */
    public record SupplierEdit(String name, String note, Boolean archived, String expectedStamp) {
    }

    private final SupplierRepository suppliers;
    private final SupplyCommands commands;
    private final DbLocks locks;

    SupplySuppliers(SupplierRepository suppliers, SupplyCommands commands, DbLocks locks) {
        this.suppliers = suppliers;
        this.commands = commands;
        this.locks = locks;
    }

    @Transactional(readOnly = true)
    public List<SupplierCard> list(String q, boolean archived) {
        String part = plain(q);
        return suppliers.findAllByOrderByNameAsc().stream().filter(s -> s.isArchived() == archived && plain(s.getName()).contains(part))
                .map(SupplySuppliers::card).toList();
    }

    public SupplierCard create(UUID key, String name, String note) {
        String n = text(name, NAME_MAX, true);
        String about = text(note, NOTE_MAX, false);
        return alone(() -> commands.alone(new Command(key, null, "SUPPLIER_NEW", List.of(n, String.valueOf(about))), SupplierCard.class, () -> {
            free(n, null);
            Supplier s = new Supplier();
            s.setName(n);
            s.setNote(about);
            return card(suppliers.saveAndFlush(s));
        }));
    }

    public SupplierCard change(long id, UUID key, SupplierEdit e) {
        return alone(() -> commands.alone(new Command(key, null, "SUPPLIER_EDIT", List.of(id, e)), SupplierCard.class, () -> {
            Supplier s = suppliers.findById(id).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
            if (!stamp(s).equals(e.expectedStamp())) {
                throw new DomainException.Conflict(SupplyError.SUPPLIER_CHANGED);
            }
            if (e.name() != null) {
                String n = text(e.name(), NAME_MAX, true);
                free(n, id);
                s.setName(n);
            }
            if (e.note() != null) {
                s.setNote(text(e.note(), NOTE_MAX, false));
            }
            if (e.archived() != null) {
                s.setArchived(e.archived());
            }
            return card(suppliers.saveAndFlush(s));
        }));
    }

    private <T> T alone(java.util.function.Supplier<T> work) {
        try (DbLocks.Held held = locks.lockWaiting(LOCK, Duration.ofSeconds(30), Duration.ofSeconds(10))
                .orElseThrow(() -> new DomainException.Conflict(SupplyError.BUSY))) {
            return work.get();
        }
    }

    private void free(String name, Long except) {
        if (suppliers.findAll().stream().anyMatch(x -> !x.getId().equals(except) && plain(x.getName()).equals(plain(name)))) {
            throw new DomainException.Conflict(SupplyError.DUPLICATE_SUPPLIER);
        }
    }

    private static String text(String s, int max, boolean required) {
        String v = s == null ? "" : s.strip();
        if (v.length() > max || required && v.isEmpty()) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        return v.isEmpty() ? null : v;
    }

    private static SupplierCard card(Supplier s) {
        return new SupplierCard(String.valueOf(s.getId()), s.getName(), s.getNote(), s.isArchived(), stamp(s));
    }

    private static String stamp(Supplier s) {
        return HexFormat.of().formatHex(SupplyJson.sha256(s.getName() + "|" + s.getNote() + "|" + s.isArchived()), 0, 8);
    }

    private static String plain(String s) {
        return s == null ? "" : s.strip().toLowerCase(Locale.ROOT);
    }
}
