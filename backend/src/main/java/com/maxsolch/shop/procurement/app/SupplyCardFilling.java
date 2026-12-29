package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.CardDraft;
import com.maxsolch.shop.catalog.app.CardsImporter;
import com.maxsolch.shop.catalog.app.CatalogDirectory;
import com.maxsolch.shop.catalog.app.CatalogDtos.CardImportItem;
import com.maxsolch.shop.catalog.app.CatalogDtos.CardsImportRequest;
import com.maxsolch.shop.catalog.app.NewProductCards;
import com.maxsolch.shop.catalog.app.ProductPhotoImport;
import com.maxsolch.shop.catalog.app.Products;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.platform.jobs.Workers;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyCards.Made;
import com.maxsolch.shop.procurement.domain.SupplyCards.CardAnswer;
import com.maxsolch.shop.procurement.domain.SupplyCards.Work;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CardGroup;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.UnaryOperator;

/**
 * Brings into the cards made by a fixed supply what was prepared for them: first the words and the characteristics, then the
 * pictures. What is left is written on the supply, so a restart loses nothing. Only what is empty in the card is filled: a person
 * may have opened it before.
 */
@Slf4j
@Component
class SupplyCardFilling {

    /** The AI finds more than a card needs; what a person listed is taken whole. */
    private static final int FOUND_PHOTOS = 3;

    private final SupplyRepository supplies;
    private final SupplyCardValues values;
    private final SupplyProjection projection;
    private final SupplyJson json;
    private final NewProductCards cards;
    private final CardsImporter importer;
    private final Products products;
    private final CatalogDirectory directory;
    private final ProductPhotoImport photos;
    private final TransactionTemplate tx;
    private final ExecutorService loader;

    SupplyCardFilling(SupplyRepository supplies, SupplyCardValues values, SupplyProjection projection, SupplyJson json, NewProductCards cards,
                      CardsImporter importer, Products products, CatalogDirectory directory, ProductPhotoImport photos,
                      PlatformTransactionManager transactions, Workers workers) {
        this.supplies = supplies;
        this.values = values;
        this.projection = projection;
        this.json = json;
        this.cards = cards;
        this.importer = importer;
        this.products = products;
        this.directory = directory;
        this.photos = photos;
        this.tx = new TransactionTemplate(transactions);
        // a full queue means the pictures are being loaded already; what is left is found again by the next tick
        this.loader = workers.bounded("supply-card-photos", 1, new ThreadPoolExecutor.DiscardPolicy(), Duration.ZERO);
    }

    /** The words and the characteristics of the cards whose offer is not being prepared any more. */
    void fill(long supplyId) {
        details(supplyId).cards().made().forEach((key, m) -> {
            if (m.filled() || preparing(details(supplyId), key)) {
                return;
            }
            try {
                move(supplyId, key, m, d -> fill(d, key, m));
            } catch (RuntimeException e) {
                log.warn("supply {}: card {} is not filled", supplyId, m.productId(), e);
                move(supplyId, key, m, d -> m.failed());
            }
        });
    }

    /** Pictures come over the network for up to a minute each: never on the thread of the timer. */
    void loadPhotosLater(List<Long> supplyIds) {
        loader.execute(() -> supplyIds.forEach(this::loadPhotos));
    }

    void loadPhotos(long supplyId) {
        details(supplyId).cards().made().forEach((key, first) -> {
            for (Made m = first; m != null && m.filled() && !m.photos().isEmpty(); m = details(supplyId).cards().made().get(key)) {
                Made seen = m;
                UnaryOperator<Made> next = Made::nextPhoto;
                try {
                    bring(seen.productId().toString(), seen.photos().getFirst());
                } catch (RuntimeException e) {
                    log.info("supply {}: a picture of card {} is not loaded: {}", supplyId, seen.productId(), e.toString());
                    next = Made::failed;
                }
                if (!move(supplyId, key, seen, ofSeen(next, seen))) {
                    return;         // somebody else is at it
                }
            }
        });
    }

    private void bring(String productId, String photo) {
        if (SupplyEdit.ownPhoto(photo)) {
            photos.attach(productId, photo);
        } else {
            photos.importPhoto(productId, photo);
        }
    }

    private interface Step {
        Made of(SupplyDetails d);
    }

    private static Step ofSeen(UnaryOperator<Made> next, Made seen) {
        return d -> next.apply(seen);
    }

    /** One step under the lock of the supply; its version stays: nobody's screen becomes old because of a picture. */
    private boolean move(long supplyId, String key, Made seen, Step step) {
        return Boolean.TRUE.equals(tx.execute(t -> {
            Supply s = supplies.lockById(supplyId).orElse(null);
            SupplyDetails d = s == null ? SupplyDetails.EMPTY : json.read(s.getDetails(), SupplyDetails.class);
            if (!seen.equals(d.cards().made().get(key))) {
                return false;
            }
            projection.headline(s, d.cards(d.cards().made(Map.of(key, step.of(d)))), null, s.getSupplierId());
            s.readingMoved();
            supplies.save(s);
            return true;
        }));
    }

    private Made fill(SupplyDetails d, String key, Made m) {
        Product p = products.findByIdForUpdate(UuidUtil.toBytes(m.productId())).orElse(null);
        if (p == null) {
            return m.filledWith(List.of());
        }
        CardGroup g = new CardGroup(key, m.productId(), "", List.of());
        CardImportItem item = item(p, g, d, values.offer(key, d));
        importer.importCards(new CardsImportRequest(List.of(item), !item.specs().isEmpty()), m.adminId());
        boolean listed = d.said().said(Facts.card(key), SupplyEdit.CARD_PHOTOS.field()) != null;
        List<String> found = values.value(SupplyEdit.CARD_PHOTOS, g, d).lines().toList();
        return m.filledWith(listed ? found : found.stream().limit(FOUND_PHOTOS).toList());
    }

    private CardImportItem item(Product p, CardGroup g, SupplyDetails d, CardAnswer o) {
        String specs = blank(p.getSpecsJson()) || "{}".equals(p.getSpecsJson()) ? values.value(SupplyEdit.CARD_SPECS, g, d) : "";
        boolean typed = d.said().said(Facts.card(g.key()), SupplyEdit.CARD_SPECS.field()) != null;
        String text = blank(p.getDescription()) ? values.value(SupplyEdit.CARD_TEXT, g, d) : p.getDescription();
        Map<String, String> texts = o == null || o.description() == null || !same(text, o.description().get("ru")) ? Map.of() : o.description();
        CardDraft draft = new CardDraft(null, null, null, specs.isEmpty() ? Map.of() : values.specs(specs), o == null || typed ? Map.of() : or(o.confidence()),
                o == null || typed ? null : o.overall(), o == null ? Map.of() : or(o.title()), texts, null, o == null || o.sources() == null ? List.of() : o.sources(),
                List.of(), o == null || typed ? Map.of() : or(o.fieldSources()), o == null ? null : o.notes());
        boolean ownTitle = o == null || o.title() == null || !same(p.getTitle(), o.title().get("ru"));
        CardImportItem i = cards.toImportItem(g.productId().toString(), draft, !ownTitle);
        String category = p.getCategoryId() == null ? values.value(SupplyEdit.CARD_CATEGORY, g, d) : "";
        String brand = p.getBrandId() == null ? values.value(SupplyEdit.CARD_BRAND, g, d) : "";
        return new CardImportItem(i.productId(), category.isEmpty() || !values.leaf(category) ? null : directory.snapshot().category(category).slug(),
                brand.isEmpty() ? null : brand, i.specs(), i.confidence(), i.overall(), blank(p.getDescription()) && !text.isEmpty() ? text : null, i.sources(),
                i.notes(), i.model(), false, null, null, null, i.translations(), false, i.fieldSources());
    }

    private static boolean preparing(SupplyDetails d, String key) {
        Work w = d.cards().works().get(key);
        return w != null && w.active();
    }

    private SupplyDetails details(long supplyId) {
        return supplies.findById(supplyId).map(s -> json.read(s.getDetails(), SupplyDetails.class)).orElse(SupplyDetails.EMPTY);
    }

    private static <V> Map<String, V> or(Map<String, V> m) {
        return m == null ? Map.of() : m;
    }

    private static boolean same(String a, String b) {
        return a != null && b != null && Objects.equals(a.strip(), b.strip());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
