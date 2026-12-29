package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.platform.security.AdminDirectory;
import com.maxsolch.shop.platform.web.CurrentActor;
import com.maxsolch.shop.procurement.domain.BatchExpense;
import com.maxsolch.shop.procurement.domain.ExpenseShares.Spread;
import com.maxsolch.shop.procurement.domain.OrderEvidence;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.evidence.Reading;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.AmountRow;
import com.maxsolch.shop.procurement.infra.BatchExpenseRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * What a supplier took on top of the goods on the order itself: the freight inside China, a fee. It gets into the accounting with the
 * order, once, and lies on the goods of that order; while the order is only checked again it goes out with it.
 */
@Component
class SupplyCharges {

    private static final int NOTE_MOST = 500;

    private final BatchExpenseRepository expenses;
    private final CurrentActor actor;
    private final AdminDirectory admins;
    private final SupplyJson json;

    SupplyCharges(BatchExpenseRepository expenses, CurrentActor actor, AdminDirectory admins, SupplyJson json) {
        this.expenses = expenses;
        this.actor = actor;
        this.admins = admins;
        this.json = json;
    }

    void book(long batchId, List<SupplyDocument> docs) {
        String by = admins.displayName(actor.userId()).orElse(null);
        List<BatchExpense> all = new ArrayList<>();
        for (SupplyDocument d : docs) {
            if (!d.live()) {
                continue;
            }
            List<AmountRow> charges = json.read(d.getEvidence(), OrderEvidence.class).amounts().stream().filter(AmountRow::onTop).toList();
            long sum = charges.stream().mapToLong(AmountRow::amountMinor).sum();
            if (sum != (d.getFreightMinor() == null ? 0 : d.getFreightMinor())) {
                throw new IllegalStateException("document " + d.getId() + ": charges " + sum + ", checked " + d.getFreightMinor());
            }
            charges.forEach(a -> all.add(expense(batchId, d, a, by)));
        }
        expenses.saveAll(all);
    }

    void drop(long batchId) {
        expenses.deleteAll(expenses.findByBatchIdOrderByIdAsc(batchId).stream().filter(e -> e.getSupplySourceKey() != null).toList());
    }

    private BatchExpense expense(long batchId, SupplyDocument d, AmountRow a, String by) {
        BatchExpense e = new BatchExpense();
        e.setBatchId(batchId);
        e.setKind((a.kind() == Reading.Kind.FREIGHT ? BatchExpense.Kind.FREIGHT : BatchExpense.Kind.OTHER).name());
        e.setAmountMinor(a.amountMinor());
        e.setCurrency(d.getCurrency());
        e.setFxRate("UAH".equals(d.getCurrency()) ? null : d.getFxRate());
        e.setSpentOn(d.getOrderedOn());
        String text = a.text() == null ? "" : a.text().trim();
        e.setNote(text.isEmpty() ? null : text.substring(0, Math.min(NOTE_MOST, text.length())));
        e.setCreatedBy(by);
        e.setSupplySourceKey(key(d.getId(), a.key()));
        e.setAllocationData(json.write(Spread.ofDocument(d.getId())));
        return e;
    }

    /** The charge {@code printed} on the order, whatever is done to its expense later. */
    static byte[] key(long document, String printed) {
        return SupplyJson.sha256("charge|" + document + "|" + printed);
    }
}
