package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.media.app.ImageStorageService;
import com.maxsolch.shop.media.app.ImageStorageService.StoredObject;
import com.maxsolch.shop.media.app.UploadValidator;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.platform.web.UploadedFile;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.domain.BatchExpenseFile;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCostChange;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.infra.BatchExpenseFileRepository;
import com.maxsolch.shop.procurement.infra.BatchExpenseRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The bills and declarations of the expenses. The bytes go to the storage before the command and leave it after the commit, so a row
 * never names a file that is not there; what no row names is removed at once.
 */
@Service
public class SupplyExpenseFiles {

    private static final int NAME_MOST = 255;

    /** The caller closes the stream. */
    public record ExpensePaper(String name, String contentType, InputStream stream) {
    }

    private final SupplyCommands commands;
    private final SupplyRepository supplies;
    private final BatchExpenseRepository expenses;
    private final BatchExpenseFileRepository files;
    private final ImageStorageService storage;
    private final UploadValidator uploads;
    private final SupplyAccess access;
    private final CurrentActor actor;
    private final AdminDirectory admins;

    public SupplyExpenseFiles(SupplyCommands commands, SupplyRepository supplies, BatchExpenseRepository expenses, BatchExpenseFileRepository files,
                              ImageStorageService storage, UploadValidator uploads, SupplyAccess access, CurrentActor actor, AdminDirectory admins) {
        this.commands = commands;
        this.supplies = supplies;
        this.expenses = expenses;
        this.files = files;
        this.storage = storage;
        this.uploads = uploads;
        this.access = access;
        this.actor = actor;
        this.admins = admins;
    }

    /** A document may come after the costs are closed: it changes no sum. */
    public SupplyMutation add(long id, long expenseId, UUID key, Long version, UploadedFile file) {
        access.requireFinance();
        uploads.validateAttachment(file);
        Command c = new Command(key, version, "EXPENSE_FILE", Arrays.asList(expenseId, name(file), hash(file)));
        SupplyMutation done = commands.done(c, id);
        if (done != null) {
            return done;
        }
        Supply seen = supplies.findById(id).filter(s -> !s.deleted()).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
        own(seen, expenseId);
        String object = storage.uploadCostingDocument(file, seen.getBatchId());
        AtomicReference<String> kept = new AtomicReference<>();
        try {
            SupplyMutation m = commands.run(id, c, s -> {
                BatchExpense e = own(s, expenseId);
                files.save(row(e, file, object));
                kept.set(object);
                return Outcome.of(told("FILE_ADDED", e));
            });
            if (kept.get() == null) {        // the same command was ahead: its own copy is kept
                storage.deleteQuietly(object);
            }
            return m;
        } catch (RuntimeException e) {
            storage.deleteQuietly(object);
            throw e;
        }
    }

    public SupplyMutation remove(long id, long expenseId, long fileId, UUID key, Long version) {
        access.requireFinance();
        AtomicReference<String> gone = new AtomicReference<>();
        SupplyMutation m = commands.run(id, new Command(key, version, "EXPENSE_FILE", List.of("remove", expenseId, fileId)), s -> {
            if (s.isFreightClosed()) {
                throw new DomainException.Conflict(SupplyError.FILE_LOCKED);
            }
            BatchExpense e = own(s, expenseId);
            BatchExpenseFile f = file(expenseId, fileId);
            files.delete(f);
            gone.set(f.getObjectKey());
            return Outcome.of(told("FILE_REMOVED", e));
        });
        if (gone.get() != null) {
            storage.deleteQuietly(gone.get());
        }
        return m;
    }

    public ExpensePaper read(long id, long expenseId, long fileId) {
        access.requireFinance();
        own(supplies.findById(id).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND)), expenseId);
        BatchExpenseFile f = file(expenseId, fileId);
        StoredObject o = storage.get(f.getObjectKey());
        if (o == null) {
            throw gone();
        }
        return new ExpensePaper(f.getFileName(), f.getContentType() != null ? f.getContentType() : o.contentType(), o.stream());
    }

    /** An expense printed on the order has its document already: the order itself, and it is made anew each time the order is fixed. */
    private BatchExpense own(Supply s, long expenseId) {
        BatchExpense e = expenses.findById(expenseId).filter(x -> x.getBatchId().equals(s.getBatchId()))
                .orElseThrow(() -> new DomainException.Conflict(SupplyError.EXPENSE_GONE));
        if (e.getSupplySourceKey() != null) {
            throw new DomainException.Conflict(SupplyError.FIELD_LOCKED);
        }
        return e;
    }

    private BatchExpenseFile file(long expenseId, long fileId) {
        return files.findById(fileId).filter(f -> f.getExpenseId() == expenseId).orElseThrow(SupplyExpenseFiles::gone);
    }

    private static DomainException gone() {
        return new DomainException.NotFound(SupplyError.FILE_GONE);
    }

    private BatchExpenseFile row(BatchExpense e, UploadedFile file, String object) {
        BatchExpenseFile f = new BatchExpenseFile();
        f.setExpenseId(e.getId());
        f.setObjectKey(object);
        f.setFileName(name(file));
        f.setContentType(file.getContentType());
        f.setSizeBytes(file.getSize());
        f.setCreatedBy(admins.displayName(actor.userId()).orElse(null));
        return f;
    }

    private static SupplyChange told(String action, BatchExpense e) {
        return new SupplyChange(1, null, null, null,
                new SupplyCostChange(action, BatchExpense.Kind.valueOf(e.getKind()), e.getAmountMinor(), e.getCurrency(), 0, 0, null, null), null);
    }

    /** The end of a long name tells more: the extension is there. */
    private static String name(UploadedFile file) {
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().trim();
        return name.isEmpty() ? "документ" : name.substring(Math.max(0, name.length() - NAME_MOST));
    }

    private static String hash(UploadedFile file) {
        try {
            return HexFormat.of().formatHex(SupplyJson.sha256(file.getBytes()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
