package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.domain.PreorderBatch;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyBox;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyTask;
import com.maxsolch.shop.procurement.domain.SupplyTask.Kind;
import com.maxsolch.shop.procurement.domain.receiving.Discrepancies;
import com.maxsolch.shop.procurement.infra.BatchExpenseRepository;
import com.maxsolch.shop.procurement.infra.PreorderBatchRepository;
import com.maxsolch.shop.procurement.infra.SupplyBoxRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Supplies that wait for the current admin: a draft waits for the one who brought it, a bill for whoever sees the money. */
@Service
public class SupplyTasks {

    /** The bill of the delivery is asked about a week after the order when no day was named. */
    private static final int BILL_DAYS = 7;

    /** @param empty no goods were found in the draft at all */
    public record SupplyToDo(long id, String title, SupplyTask task, int lines, boolean empty) {
    }

    private final SupplyRepository supplies;
    private final SupplyBoxRepository boxes;
    private final PreorderBatchRepository batches;
    private final BatchExpenseRepository expenses;
    private final SupplyAccess access;
    private final CurrentActor actor;
    private final SupplyJson json;
    private final ShopZone zone;

    public SupplyTasks(SupplyRepository supplies, SupplyBoxRepository boxes, PreorderBatchRepository batches, BatchExpenseRepository expenses,
                       SupplyAccess access, CurrentActor actor,
                       SupplyJson json, ShopZone zone) {
        this.supplies = supplies;
        this.boxes = boxes;
        this.batches = batches;
        this.expenses = expenses;
        this.access = access;
        this.actor = actor;
        this.json = json;
        this.zone = zone;
    }

    /** Callers without an admin (the badge of the push) get none: what waits depends on who looks. */
    @Transactional(readOnly = true)
    public List<SupplyToDo> open(Instant now) {
        if (!actor.isPresent()) {
            return List.of();
        }
        List<Supply> all = supplies.unfinished();
        Map<Long, List<SupplyBox>> opened = boxes.findBySupplyIdIn(all.stream().map(Supply::getId).toList()).stream()
                .collect(Collectors.groupingBy(SupplyBox::getSupplyId));
        Map<Long, PreorderBatch> terms = batches.findAllById(all.stream().map(Supply::getBatchId).filter(Objects::nonNull).toList()).stream()
                .collect(Collectors.toMap(PreorderBatch::getId, Function.identity()));
        Set<Long> billed = terms.isEmpty() ? Set.of() : expenses.billed(terms.keySet());
        boolean finance = access.finance();
        return all.stream().map(s -> {
            SupplyDetails d = json.read(s.getDetails(), SupplyDetails.class);
            PreorderBatch b = s.getBatchId() == null ? null : terms.get(s.getBatchId());
            return SupplyTask.of(facts(s, d, opened.getOrDefault(s.getId(), List.of()), b, billed), now, zone.zone())
                    .filter(t -> t.kind() == Kind.CHECK ? access.mayChange(s) : t.kind() != Kind.FREIGHT_BILL || finance)
                    .map(t -> new SupplyToDo(s.getId(), s.getTitle(), t, d.tally().lines(), d.tally().lines() == 0)).orElse(null);
        }).filter(Objects::nonNull).toList();
    }

    private SupplyTask.Facts facts(Supply s, SupplyDetails d, List<SupplyBox> own, PreorderBatch b, Set<Long> billed) {
        int aside = 0;
        Instant since = null;
        for (SupplyBox x : own) {
            int left = x.getState() == SupplyBox.State.POSTED ? json.read(x.getDiscrepancies(), Discrepancies.class).open() : 0;
            if (left > 0 && (since == null || x.getPostedAt().isBefore(since))) {
                since = x.getPostedAt();
            }
            aside += left;
        }
        return new SupplyTask.Facts(s.getPhase(), s.getReviewRev(), s.getUpdatedAt(), d.questions().size(),
                own.stream().anyMatch(x -> x.getState() == SupplyBox.State.COUNTING), aside, since, b == null ? null : term(b), b == null ? null : bill(s, d, b, billed.contains(b.getId())));
    }

    private static LocalDate term(PreorderBatch b) {
        return b.getEtaTo() != null ? b.getEtaTo() : b.getEtaFrom();
    }

    /**
     * The day somebody named, or a week after the order; the goods are here — at once. What was never said about an order of the old
     * screen is not asked about.
     */
    private LocalDate bill(Supply s, SupplyDetails d, PreorderBatch b, boolean billed) {
        boolean asked = switch (s.getFreightState()) {
            case WAITING -> true;
            case UNKNOWN -> !Boolean.TRUE.equals(d.legacy()) && b.getArrivedAt() != null;
            case INVOICED -> !Boolean.TRUE.equals(d.legacy()) && !billed;
            case INCLUDED, FREE -> false;
        };
        if (!asked || s.isFreightClosed()) {
            return null;
        }
        if (s.getFreightState() != Supply.Freight.WAITING && b.getArrivedAt() != null) {
            return LocalDate.ofInstant(b.getArrivedAt(), zone.zone());
        }
        return s.getFreightDue() != null ? s.getFreightDue() : LocalDate.ofInstant(s.getCreatedAt(), zone.zone()).plusDays(BILL_DAYS);
    }
}
