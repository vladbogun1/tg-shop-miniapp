package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.media.app.ImageStorageService;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.app.ExpenseBasis.Basis;
import com.maxsolch.shop.procurement.app.SupplyCommands.Command;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.app.SupplyCostPlan.Spent;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostAction;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostCommand;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostPreview;
import com.maxsolch.shop.procurement.app.SupplyCostViews.SupplyCostView;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.domain.BatchExpenseFile;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyChange.Said;
import com.maxsolch.shop.procurement.domain.SupplyChange.SupplyCostChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.infra.BatchExpenseFileRepository;
import com.maxsolch.shop.procurement.infra.BatchExpenseRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchItemRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * What was paid for a supply besides its goods. Every change is looked at first: what the units will cost and what it does to the profit
 * of those already sold. When everything is paid the costs are closed; a later bill opens them with a reason and gives a new revision.
 */
@Service
public class SupplyCosts {

    private final SupplyCommands commands;
    private final SupplyRepository supplies;
    private final SupplyLineRepository lines;
    private final PreorderBatchRepository batches;
    private final PreorderBatchItemRepository receipts;
    private final BatchExpenseRepository expenses;
    private final BatchExpenseFileRepository files;
    private final ImageStorageService storage;
    private final SupplyBoxes boxes;
    private final ExpenseBasis basis;
    private final ReceiptExpenses shares;
    private final SupplyCostLook look;
    private final SupplyProjection projection;
    private final SupplyAccess access;
    private final ReceiptTokens tokens;
    private final CurrentActor actor;
    private final AdminDirectory admins;
    private final SupplyJson json;

    public SupplyCosts(SupplyCommands commands, SupplyRepository supplies, SupplyLineRepository lines, PreorderBatchRepository batches,
                       PreorderBatchItemRepository receipts, BatchExpenseRepository expenses, BatchExpenseFileRepository files, ImageStorageService storage,
                       SupplyBoxes boxes, ExpenseBasis basis, ReceiptExpenses shares,
                       SupplyCostLook look, SupplyProjection projection, SupplyAccess access, ReceiptTokens tokens, CurrentActor actor, AdminDirectory admins,
                       SupplyJson json) {
        this.commands = commands;
        this.supplies = supplies;
        this.lines = lines;
        this.batches = batches;
        this.receipts = receipts;
        this.expenses = expenses;
        this.files = files;
        this.storage = storage;
        this.boxes = boxes;
        this.basis = basis;
        this.shares = shares;
        this.look = look;
        this.projection = projection;
        this.access = access;
        this.tokens = tokens;
        this.actor = actor;
        this.admins = admins;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public SupplyCostView view(long id) {
        access.requireFinance();
        Supply s = supply(id);
        requirePhase(s);
        List<SupplyLine> own = boxes.own(id);
        return look.view(s, basis.of(s.getBatchId(), own), own);
    }

    @Transactional(readOnly = true)
    public SupplyCostPreview preview(long id, SupplyCostCommand c) {
        access.requireFinance();
        Supply s = supply(id);
        requirePossible(s, batches.findById(Objects.requireNonNullElse(s.getBatchId(), 0L)).orElse(null), c);
        List<SupplyLine> own = boxes.own(id);
        Basis b = basis.of(s.getBatchId(), own);
        return look.preview(s, b, own, SupplyCostPlan.of(b, c), c);
    }

    public SupplyMutation apply(long id, UUID key, Long version, SupplyCostCommand c, String token) {
        access.requireFinance();
        List<String> papers = new ArrayList<>();
        SupplyMutation m = commands.run(id, new Command(key, version, "COSTS", Arrays.asList(c, token)), s -> {
            papers.clear();
            PreorderBatch batch = s.getBatchId() == null ? null : batches.findForUpdate(s.getBatchId()).orElseThrow();
            requirePossible(s, batch, c);
            if ((c.action() == SupplyCostAction.CLOSE && s.isFreightClosed()) || (c.action() == SupplyCostAction.OPEN && !s.isFreightClosed())) {
                return Outcome.same();
            }
            String why = s.isFreightClosed() ? SupplyReason.required(c.reason()) : c.reason() == null || c.reason().isBlank() ? null : SupplyReason.required(c.reason());
            List<SupplyLine> own = boxes.own(id);
            Basis b = basis.of(s.getBatchId(), own);
            SupplyCostPlan plan = SupplyCostPlan.of(b, c);
            SupplyCostPreview now = look.preview(s, b, own, plan, c);
            requireAgreed(s, c, token, now);
            weigh(b, own, plan.grams());
            papers.addAll(write(s, b, plan));
            List<Said> said = billed(s, plan);
            shares.spread(s.getBatchId(), own);
            boolean closed = c.action() == SupplyCostAction.CLOSE;
            batch.setCostsFinal(closed);
            batches.save(batch);
            s.costsClosed(closed);
            s.costsChanged();
            return Outcome.of(new SupplyChange(1, said, null, null, told(c, b, plan, now), null)).because(why);
        });
        papers.forEach(storage::deleteQuietly);
        return m;
    }

    private Supply supply(long id) {
        return supplies.findById(id).filter(x -> !x.deleted()).orElseThrow(() -> new DomainException.NotFound(SupplyError.NOT_FOUND));
    }

    private static void requirePhase(Supply s) {
        if (s.getBatchId() == null || s.getPhase().draft() || s.getPhase() == Supply.Phase.CANCELLED || s.getPhase() == Supply.Phase.MERGED) {
            throw new DomainException.Conflict(SupplyError.WRONG_PHASE);
        }
    }

    private static void requirePossible(Supply s, PreorderBatch batch, SupplyCostCommand c) {
        if (c == null || c.action() == null) {
            throw new DomainException.BadRequest(SupplyError.VALIDATION);
        }
        requirePhase(s);
        SupplyReceiving.requireReceivable(s, batch);
    }

    private void requireAgreed(Supply s, SupplyCostCommand c, String token, SupplyCostPreview now) {
        if (now.duplicate() && !c.again()) {
            throw new DomainException.Conflict(SupplyError.DUPLICATE_EXPENSE);
        }
        if (now.belowZero() && !c.belowZero()) {
            throw new DomainException.Conflict(SupplyError.COST_BELOW_ZERO);
        }
        if (c.action() == SupplyCostAction.CLOSE && !now.gaps().isEmpty()) {
            throw new DomainException.Conflict(SupplyError.COSTS_NOT_READY).withDetails(Map.of("gaps", now.gaps()));
        }
        if (!tokens.good(token, look.state(s, c, now))) {
            throw new DomainException.Conflict(SupplyError.PREVIEW_CHANGED).withDetails(Map.of("preview", now));
        }
    }

    private void weigh(Basis b, List<SupplyLine> own, Map<Long, Integer> grams) {
        if (grams.isEmpty()) {
            return;
        }
        own.stream().filter(l -> grams.containsKey(l.getId())).forEach(l -> l.weighs(grams.get(l.getId())));
        lines.saveAll(own);
        b.receipts().stream().filter(i -> grams.containsKey(i.getSupplyLineId())).forEach(i -> i.setWeightG(grams.get(i.getSupplyLineId())));
        receipts.saveAll(b.receipts());
    }

    /** @return the documents nothing names any more: their rows go with the expense */
    private List<String> write(Supply s, Basis b, SupplyCostPlan plan) {
        Spent x = plan.asked();
        if (x == null) {
            if (plan.row() < 0) {
                return List.of();
            }
            BatchExpense gone = b.expenses().get(plan.row());
            List<String> papers = files.findByExpenseId(gone.getId()).stream().map(BatchExpenseFile::getObjectKey).toList();
            expenses.delete(gone);
            return papers;
        }
        BatchExpense e = plan.row() < 0 ? new BatchExpense() : b.expenses().get(plan.row());
        if (plan.row() < 0) {
            e.setBatchId(s.getBatchId());
            e.setCreatedBy(admins.displayName(actor.userId()).orElse(null));
        }
        e.setBatchItemId(null);
        e.setKind(x.kind().name());
        e.setAmountMinor(x.amountMinor());
        e.setCurrency(x.currency());
        e.setFxRate(x.rate());
        e.setSpentOn(x.spentOn());
        e.setNote(x.note());
        e.setAllocationData(json.write(x.spread()));
        expenses.save(e);
        return List.of();
    }

    /** The bill has come: nobody has to say so once more. */
    private List<Said> billed(Supply s, SupplyCostPlan plan) {
        List<Said> said = new ArrayList<>();
        if (plan.asked() != null && plan.asked().bill() && s.getFreightState() != Supply.Freight.INVOICED) {
            SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
            Fact billed = new Fact(Supply.Freight.INVOICED.name(), Facts.SUPPLY);
            SupplyEdits.say(said, d, Facts.SUPPLY, Field.FREIGHT, billed);
            projection.headline(s, d.with(Map.of(Facts.key(Facts.SUPPLY, Field.FREIGHT), billed)), null, s.getSupplierId());
        }
        return said;
    }

    private static SupplyCostChange told(SupplyCostCommand c, Basis b, SupplyCostPlan plan, SupplyCostPreview now) {
        Spent x = plan.asked() != null ? plan.asked() : plan.row() < 0 ? null : Spent.of(b.expenses().get(plan.row()), b.spreads().get(plan.row()));
        return new SupplyCostChange(c.action().name(), x == null ? null : x.kind(), x == null ? null : x.amountMinor(), x == null ? null : x.currency(),
                now.impact().units(), now.impact().sold(), now.impact().profitBeforeMinor(), now.impact().profitAfterMinor());
    }
}
