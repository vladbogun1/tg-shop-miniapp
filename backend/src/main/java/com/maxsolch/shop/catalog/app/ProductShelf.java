package com.maxsolch.shop.catalog.app;

import com.maxsolch.shop.catalog.domain.CatalogError;
import com.maxsolch.shop.catalog.domain.CatalogSnapshot;
import com.maxsolch.shop.catalog.domain.LineKey;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductShelved;
import com.maxsolch.shop.catalog.domain.ShelfPlan;
import com.maxsolch.shop.catalog.infra.ProductRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Whether a card is in the shop, as a supply decides it: shown, hidden, or shown by itself when the goods come. A card is shown only
 * complete, and never disappears from under the people waiting for it without a word. The site is told by the caller.
 */
@Service
public class ProductShelf {

    /** What a card cannot be shown without. */
    public enum Lack { PRICE, CATEGORY, PHOTO, SPECS }

    /**
     * @param free   units nobody keeps
     * @param people waiting for the product or holding it, {@code held} — units kept for them
     */
    public record OnShelf(UUID id, String title, String picture, boolean active, boolean archived, long priceMinor, int stock, int free, int people,
                          int held, Set<Lack> missing, ShelfPlan plan) {
    }

    private final ProductRepository products;
    private final CatalogDirectory directory;
    private final ProductQueues queues;
    private final HeldUnits holds;
    private final DomainEvents events;

    ProductShelf(ProductRepository products, CatalogDirectory directory, ProductQueues queues, HeldUnits holds, DomainEvents events) {
        this.products = products;
        this.directory = directory;
        this.queues = queues;
        this.holds = holds;
        this.events = events;
    }

    /** @param lock nobody may change the cards until the end of the transaction of the caller; the order is the same everywhere */
    @Transactional
    public List<OnShelf> look(Collection<UUID> ids, boolean lock) {
        CatalogSnapshot catalog = directory.load();
        Map<String, int[]> waiting = queues.waitingByProduct();
        Map<String, Integer> held = holds.heldByLine();
        return ids.stream().map(UUID::toString).distinct().sorted().map(id -> {
            byte[] key = UuidUtil.toBytes(id);
            Optional<Product> p = lock ? products.findByIdForUpdate(key) : products.findById(key);
            return look(p.orElseThrow(() -> new DomainException.NotFound(CatalogError.PRODUCT_NOT_FOUND)), catalog, waiting, held);
        }).toList();
    }

    @Caching(evict = {@CacheEvict(value = "products", allEntries = true), @CacheEvict(value = "productById", allEntries = true),
            @CacheEvict(value = "catalogSchema", allEntries = true)})
    @Transactional
    public void show(UUID id, long adminId, String why) {
        Product p = locked(id);
        if (!missing(p, directory.load()).isEmpty() || p.isArchived()) {
            throw new DomainException.Conflict(CatalogError.CARD_NOT_READY);
        }
        put(p, true, adminId, why);
    }

    /** Everybody waiting for it or holding it is told and leaves the queue: whoever calls has asked about them. */
    @Caching(evict = {@CacheEvict(value = "products", allEntries = true), @CacheEvict(value = "productById", allEntries = true),
            @CacheEvict(value = "catalogSchema", allEntries = true)})
    @Transactional
    public void hide(UUID id, long adminId, String why) {
        put(locked(id), false, adminId, why);
        queues.closeFor(UuidUtil.toBytes(id));
    }

    /** @param plan null — nothing is decided */
    @Transactional
    public void plan(UUID id, ShelfPlan plan) {
        Product p = locked(id);
        p.planShelf(plan);
        products.save(p);
    }

    /** Units of a locked product have come and the queue has had its share. @return whether the card was shown because of it */
    @Caching(evict = {@CacheEvict(value = "products", allEntries = true), @CacheEvict(value = "productById", allEntries = true),
            @CacheEvict(value = "catalogSchema", allEntries = true)})
    @Transactional
    public boolean arrived(Product p) {
        ShelfPlan plan = p.getShelfPlan();
        if (p.isActive() || p.isArchived() || plan == null || plan.getState() != ShelfPlan.State.LATER) {
            return false;
        }
        CatalogSnapshot catalog = directory.load();
        if (!missing(p, catalog).isEmpty() || look(p, catalog, Map.of(), holds.heldByLine()).free() <= 0) {
            return false;
        }
        put(p, true, plan.getAdminId(), "приехал товар");
        p.planShelf(plan.to(ShelfPlan.State.SHOWN));
        products.save(p);
        return true;
    }

    /**
     * Units of a locked product were taken back: a card that was shown because of them is hidden again and waits for the next ones,
     * and so is a card that is about to lose its price.
     *
     * @return false — people wait for the card, so it stays, and its price with it
     */
    @Caching(evict = {@CacheEvict(value = "products", allEntries = true), @CacheEvict(value = "productById", allEntries = true),
            @CacheEvict(value = "catalogSchema", allEntries = true)})
    @Transactional
    public boolean takenBack(Product p, boolean priceless, long adminId) {
        ShelfPlan plan = p.getShelfPlan();
        boolean planned = plan != null && plan.getState() == ShelfPlan.State.SHOWN;
        if (!p.isActive() || !priceless && !(planned && p.availableUnits() == 0)) {
            return true;
        }
        if (queues.waitingByProduct().containsKey(UuidUtil.toString(p.getId()))) {
            return false;
        }
        put(p, false, adminId, "приход отменён");
        p.planShelf(planned ? plan.to(ShelfPlan.State.LATER) : null);
        products.save(p);
        return true;
    }

    private void put(Product p, boolean shown, long adminId, String why) {
        p.showInShop(shown);
        ProductPublishing.syncUnfinished(p);
        products.save(p);
        events.publish(new ProductShelved(UuidUtil.toUuid(p.getId()), shown, adminId, why));
    }

    private Product locked(UUID id) {
        return products.findByIdForUpdate(UuidUtil.toBytes(id)).orElseThrow(() -> new DomainException.NotFound(CatalogError.PRODUCT_NOT_FOUND));
    }

    private static OnShelf look(Product p, CatalogSnapshot catalog, Map<String, int[]> waiting, Map<String, Integer> held) {
        String id = UuidUtil.toString(p.getId());
        int kept = (p.hasVariants() ? p.getVariants().stream().map(v -> LineKey.of(p.getId(), v.getId())) : Stream.of(LineKey.of(p.getId(), null)))
                .mapToInt(k -> held.getOrDefault(k, 0)).sum();
        int[] people = waiting.get(id);
        return new OnShelf(UUID.fromString(id), p.getTitle(), p.firstImageUrl(), p.isActive(), p.isArchived(), p.getPriceMinor(), p.availableUnits(),
                Math.max(0, p.availableUnits() - kept), people == null ? 0 : people[0], kept, missing(p, catalog), p.getShelfPlan());
    }

    private static Set<Lack> missing(Product p, CatalogSnapshot catalog) {
        Set<Lack> out = EnumSet.noneOf(Lack.class);
        if (p.getPriceMinor() <= 0) {
            out.add(Lack.PRICE);
        }
        if (p.getCategoryId() == null) {
            out.add(Lack.CATEGORY);
        }
        if (p.firstImageUrl() == null) {
            out.add(Lack.PHOTO);
        }
        if (!catalog.missingRequired(ProductCatalogFields.categoryId(p), ProductCatalogFields.specs(p)).isEmpty()) {
            out.add(Lack.SPECS);
        }
        return out;
    }
}
