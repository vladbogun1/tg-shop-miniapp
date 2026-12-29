package com.maxsolch.shop.catalog.app;

import com.maxsolch.shop.ai.app.AiApplySteps;
import com.maxsolch.shop.audit.app.AdminAuditService;
import com.maxsolch.shop.site.app.SiteRevalidator;
import com.maxsolch.shop.platform.jobs.DbLocks;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What the admin does with a product, one method per button: runs {@link AdminProductService}, writes the audit entry
 * after its transaction has committed and rebuilds the site pages the product appears on. The controller only turns
 * the request into these arguments. Not {@code @Transactional}: the audit entries are written on their own.
 */
@Service
public class AdminProducts {

    private final AdminProductService products;
    private final ProductQuickEdit quickEdit;
    private final AdminAuditService audit;
    private final SiteRevalidator siteRevalidator;
    private final AiApplySteps applySteps;
    private final NewCardLock newCards;

    public AdminProducts(AdminProductService products, ProductQuickEdit quickEdit, AdminAuditService audit,
                         SiteRevalidator siteRevalidator, AiApplySteps applySteps, NewCardLock newCards) {
        this.products = products;
        this.quickEdit = quickEdit;
        this.audit = audit;
        this.siteRevalidator = siteRevalidator;
        this.applySteps = applySteps;
        this.newCards = newCards;
    }

    public AdminProductDto create(ProductUpsertRequest req) {
        AdminProductDto created;
        try (DbLocks.Held held = newCards.take()) {
            created = products.create(req);
        }
        audit.record("PRODUCT_CREATE", "PRODUCT", created.id(), created.title());
        return revalidated(created, null);
    }

    public AdminProductDto update(String id, ProductUpsertRequest req, boolean force) {
        // Read before the save: the journal shows what changed, the site rebuilds the old slug and
        // the categories the product is leaving.
        AdminProductDto before = products.get(id);
        AdminProductDto updated = products.update(id, req, force);
        audit.record("PRODUCT_UPDATE", "PRODUCT", id, ProductChangeSummary.changes(before, updated)
                + ProductChangeSummary.catalog(before, updated)
                + ProductChangeSummary.writeoff(before, updated, req)
                + (force && !before.active() && updated.active() ? ", выложен без оформления" : ""));
        return revalidated(updated, before);
    }

    /** Price and/or stock from the list: the same journal words as a full save, marked as a quick edit. */
    public AdminProductDto quickEdit(String id, ProductQuickEditRequest req) {
        AdminProductDto before = products.get(id);
        AdminProductDto updated = quickEdit.apply(id, req);
        audit.record("PRODUCT_UPDATE", "PRODUCT", id, ProductChangeSummary.changes(before, updated)
                + ProductChangeSummary.writeoff(before, updated, req.stockReason(), req.stockNote())
                + ", быстрая правка в списке");
        return revalidated(updated, before);
    }

    public AdminProductDto setActive(String id, boolean active, boolean force) {
        return setActive(id, active, force, null);
    }

    /**
     * {@code applyId}: «Сохранить цену и выложить» after an AI answer was applied — publishing is then a step of that
     * application ({@link AiApplySteps}), and «Отменить применение» hides the product again.
     */
    public AdminProductDto setActive(String id, boolean active, boolean force, Long applyId) {
        AdminProductDto saved = applySteps.within(applyId, CardAiJobs.SUBJECT, id,
                () -> products.setActive(id, active, force));
        // Journal after the fact: a 404 must not leave a "показан" entry for something that never happened.
        audit.record("PRODUCT_ACTIVE", "PRODUCT", id, active ? "показан" : "скрыт");
        return revalidated(saved, null);
    }

    public AdminProductDto setArchived(String id, boolean archived) {
        AdminProductDto saved = products.setArchived(id, archived);
        audit.record("PRODUCT_ARCHIVE", "PRODUCT", id, archived ? "в архив" : "из архива");
        return revalidated(saved, null);
    }

    /** The stock was put right outside the product form: the site shows it, the journal is the caller's. */
    public void stockChanged(String id) {
        revalidated(products.get(id), null);
    }

    /**
     * Rebuild the site pages this product appears on (no-op when revalidation is off): its page,
     * its category path (leaf and parent) and «Уценка» — and, after an edit, the path and slug it had
     * before, or a product moved out of a category kept showing there until ISR expiry.
     */
    private AdminProductDto revalidated(AdminProductDto p, AdminProductDto before) {
        Set<String> categories = new LinkedHashSet<>(pathSlugs(p));
        if (before != null) {
            categories.addAll(pathSlugs(before));
        }
        if (!"NEW".equals(p.condition()) || (before != null && !"NEW".equals(before.condition()))) {
            categories.add(MarkdownCollection.SLUG);
        }
        siteRevalidator.productChanged(p.slug(), before == null ? null : before.slug(), categories);
        return p;
    }

    /** The category path root → leaf ({@code tags} carries it). */
    private static List<String> pathSlugs(AdminProductDto p) {
        return p.tags() == null ? List.of() : p.tags().stream().map(t -> t.slug()).toList();
    }
}
