package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.catalog.app.ProcurementCatalog.ShopCard;
import com.maxsolch.shop.platform.time.ShopZone;
import com.maxsolch.shop.platform.tx.DomainEvents;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyDocument;
import com.maxsolch.shop.procurement.domain.SupplyEvents;
import com.maxsolch.shop.procurement.domain.SupplyOcr;
import com.maxsolch.shop.procurement.domain.evidence.CatalogMatcher.Offer;
import com.maxsolch.shop.procurement.domain.evidence.Dictionary;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Facts.Fact;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.PriceGuard.Purchase;
import com.maxsolch.shop.procurement.domain.evidence.Reading;
import com.maxsolch.shop.procurement.domain.evidence.Review;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Known;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Overlap;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.PageReadings;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Document;
import com.maxsolch.shop.procurement.domain.evidence.VariantParser;
import com.maxsolch.shop.procurement.domain.reading.PageStrips;
import com.maxsolch.shop.procurement.domain.reading.ReadingRound;
import com.maxsolch.shop.procurement.domain.reading.Readings;
import com.maxsolch.shop.procurement.domain.reading.SupplyPages;
import com.maxsolch.shop.procurement.infra.SupplyDocumentRepository;
import com.maxsolch.shop.procurement.infra.SupplyLookups;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Runs the review of a draft ({@link Review}) and writes what it gave ({@link SupplyProjection}). Always over the whole supply: a
 * screenshot added later may continue an order begun on an earlier one. The caller holds the lock of the supply.
 */
@Component
class SupplyReview {

    private final SupplyDocumentRepository documents;
    private final SupplyProjection projection;
    private final ProcurementCatalog catalog;
    private final SupplyLookups lookups;
    private final SupplyOcr ocr;
    private final SupplyJson json;
    private final DomainEvents events;
    private final Clock clock;
    private final ShopZone zone;
    private final Review review;
    private final VariantParser parser;

    SupplyReview(SupplyDocumentRepository documents, SupplyProjection projection, ProcurementCatalog catalog, SupplyLookups lookups, SupplyOcr ocr,
                 SupplyJson json, DomainEvents events, Clock clock, ShopZone zone) {
        this.documents = documents;
        this.projection = projection;
        this.catalog = catalog;
        this.lookups = lookups;
        this.ocr = ocr;
        this.json = json;
        this.events = events;
        this.clock = clock;
        this.zone = zone;
        Dictionary dictionary = dictionary();
        this.review = new Review(dictionary);
        this.parser = new VariantParser(dictionary);
    }

    /** @param details with what people said by now */
    void run(Supply s, SupplyDetails details) {
        List<SupplyDocument> docs = documents.lockOf(s.getId());
        ReviewResult r = review.evaluate(input(s, docs, details, null));
        projection.write(s, docs, details, r, reading(docs));
        r.documents().stream().filter(d -> d.currency() != null && !"UAH".equals(d.currency())).collect(Collectors.toMap(Document::currency, d -> d,
                (first, next) -> first)).values().stream().filter(d -> wantsRate(details, d))
                .forEach(d -> events.publish(new SupplyEvents.RateNeeded(s.getId(), s.getVersion(), d.currency(), rateDay(d.orderedOn()))));
    }

    /** One rate for a currency of the supply: of the day of its first order, as soon as the day is known. */
    private boolean wantsRate(SupplyDetails details, Document d) {
        SupplyDetails.DayRate official = details.rates().get(d.currency());
        return details.said().said(Facts.rate(d.currency()), Field.RATE) == null
                && (official == null || d.orderedOn() != null && !official.on().equals(rateDay(d.orderedOn())));
    }

    /** What it would be; nothing is written. @param documentId the upload whose newer reading is taken; null — as it is now */
    ReviewResult with(Supply s, SupplyDetails details, Long documentId) {
        return review.evaluate(input(s, documents.findBySupplyIdOrderById(s.getId()), details, documentId));
    }

    /** The first reading of some pictures is not over: what they add is not known yet. */
    private boolean reading(List<SupplyDocument> docs) {
        return docs.stream().anyMatch(d -> current(d) != null && !current(d).ended());
    }

    /** @param newer the upload whose newer reading is taken; null — none */
    private ReviewInput input(Supply s, List<SupplyDocument> docs, SupplyDetails details, Long newer) {
        List<PageReadings> pages = new ArrayList<>();
        Map<String, Reading.Block> closer = new HashMap<>();
        List<Overlap> overlaps = new ArrayList<>();
        for (SupplyDocument d : docs) {
            Readings all = json.read(d.getReadings(), Readings.class);
            ReadingRound r = d.getId().equals(newer) ? all.latest() : all.current();
            if (r != null && r.ended() && details.said().said(Facts.upload(d.getId()), Field.UPLOAD) == null) {
                pages.addAll(r.pages());
                closer.putAll(r.closer());
                overlaps.addAll(PageStrips.overlaps(json.read(d.getFileManifest(), SupplyPages.class)));
            }
        }
        List<ShopCard> cards = catalog.all();
        Map<String, BigDecimal> rates = new HashMap<>();
        details.rates().forEach((c, r) -> rates.put(c, r.rate()));
        details.facts().forEach((k, f) -> {
            if (k.endsWith("|" + Field.RATE)) {
                rates.put(k.substring(Facts.rate("").length(), k.indexOf('|')), new BigDecimal(f.value()));
            }
        });
        return new ReviewInput(pages, closer, overlaps, details.typed(), details.said(), rates, offers(cards), prices(cards, s.getId()), Map.of(),
                ocr.abilities(), zone.today(clock));
    }

    /** null — nothing is known yet. A rate a person typed stands above the official one. */
    static BigDecimal rate(SupplyDetails details, String currency) {
        Fact typed = details.said().said(Facts.rate(currency), Field.RATE);
        SupplyDetails.DayRate official = details.rates().get(currency);
        return typed != null ? new BigDecimal(typed.value()) : official == null ? null : official.rate();
    }

    private ReadingRound current(SupplyDocument d) {
        return json.read(d.getReadings(), Readings.class).current();
    }

    private List<Offer> offers(List<ShopCard> cards) {
        List<Offer> out = new ArrayList<>();
        for (ShopCard c : cards) {
            if (c.variants().isEmpty()) {
                out.add(new Offer(c.id(), null, parser.offer(c.title(), null), c.archived()));
            }
            c.variants().forEach(v -> out.add(new Offer(c.id(), v.id(), parser.offer(c.title(), v.name()), c.archived())));
        }
        return out;
    }

    /** A purchase recorded without the variant speaks for no execution in particular and is not taken for one. */
    private Map<String, Known> prices(List<ShopCard> cards, long supplyId) {
        Map<String, List<Purchase>> bought = new HashMap<>();
        lookups.bought(supplyId).forEach(b -> bought.computeIfAbsent(Known.key(b.productId(), b.variantId()), k -> new ArrayList<>())
                .add(new Purchase(b.unitMinor(), b.on())));
        Map<String, Known> out = new HashMap<>();
        for (ShopCard c : cards) {
            Long retail = c.priceMinor() > 0 ? c.priceMinor() : null;
            List<String> keys = c.variants().isEmpty() ? List.of(Known.key(c.id(), null)) : c.variants().stream().map(v -> Known.key(c.id(), v.id())).toList();
            keys.forEach(k -> out.put(k, new Known(retail, bought.getOrDefault(k, List.of()))));
        }
        return out;
    }

    /** The day the rate is taken for: of the order, never a day that has not come. */
    private LocalDate rateDay(LocalDate orderedOn) {
        LocalDate today = zone.today(clock);
        return Objects.requireNonNullElse(orderedOn, today).isAfter(today) ? today : Objects.requireNonNullElse(orderedOn, today);
    }

    private static Dictionary dictionary() {
        try (var in = new ClassPathResource("procurement/evidence/dictionary-1.txt").getInputStream()) {
            return Dictionary.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
