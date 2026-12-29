package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.app.AiJobDto;
import com.maxsolch.shop.ai.app.AiJobs;
import com.maxsolch.shop.ai.app.AiOutcome;
import com.maxsolch.shop.ai.app.AiServerJobs;
import com.maxsolch.shop.ai.domain.AiFeature;
import com.maxsolch.shop.ai.domain.JobMode;
import com.maxsolch.shop.ai.domain.JobStatus;
import com.maxsolch.shop.catalog.app.NewProductCards;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.procurement.app.SupplyCommands.Outcome;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyCards;
import com.maxsolch.shop.procurement.domain.SupplyCards.CardAnswer;
import com.maxsolch.shop.procurement.domain.SupplyCards.Work;
import com.maxsolch.shop.procurement.domain.SupplyChange;
import com.maxsolch.shop.procurement.domain.SupplyDetails;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.CardGroup;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Member;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One move of the cards the AI prepares: starts what waits, takes what is ready. The start and a failure are progress and leave the
 * version alone; an answer changes the cards and is an event of the supply. An answer nobody waits for any more is thrown away.
 */
@Component
class SupplyCardWork {

    static final String SUBJECT = "SUPPLY_CARD";

    private final SupplyRepository supplies;
    private final SupplyLineRepository lines;
    private final SupplyCommands commands;
    private final SupplyProjection projection;
    private final SupplyCardValues values;
    private final SupplyJson json;
    private final NewProductCards cards;
    private final AiServerJobs jobs;
    private final AiOutcome outcomes;
    private final TransactionTemplate tx;

    SupplyCardWork(SupplyRepository supplies, SupplyLineRepository lines, SupplyCommands commands, SupplyProjection projection, SupplyCardValues values,
                   SupplyJson json, NewProductCards cards, AiServerJobs jobs, AiOutcome outcomes, PlatformTransactionManager transactions) {
        this.supplies = supplies;
        this.lines = lines;
        this.commands = commands;
        this.projection = projection;
        this.values = values;
        this.json = json;
        this.cards = cards;
        this.jobs = jobs;
        this.outcomes = outcomes;
        this.tx = new TransactionTemplate(transactions);
    }

    void advance(long supplyId) {
        SupplyDetails d = supplies.findById(supplyId).map(this::details).orElse(SupplyDetails.EMPTY);
        d.cards().works().forEach((key, w) -> {
            if (w.state() == SupplyCards.State.WAITING) {
                start(supplyId, d, key, w);
            } else if (w.state() == SupplyCards.State.WORKING) {
                jobs.read(w.job(), w.adminId()).ifPresentOrElse(j -> take(supplyId, key, w, j), () -> quietly(supplyId, key, w, x -> x.failed("задача ИИ не найдена")));
            }
        });
    }

    private void start(long supplyId, SupplyDetails d, String key, Work w) {
        CardGroup g = d.cards().group(key).orElse(null);
        if (g == null) {
            quietly(supplyId, key, w, x -> x.failed("этой карточки в поставке больше нет"));
            return;
        }
        try {
            String own = promptKey(supplyId, key);
            long job = jobs.start(w.adminId(), new AiJobs.CreateJob(AiFeature.CARD, SUBJECT, "s" + supplyId + "-" + own, null, JobMode.NORMAL, "medium", 1,
                    cards.prompt(List.of(input(supplyId, d, g, own))), "supply-card-2"), List.of());
            quietly(supplyId, key, w, x -> x.started(job));
        } catch (DomainException e) {
            quietly(supplyId, key, w, x -> x.failed(SupplyDraftReasons.of(e.getCode())));
        }
    }

    private NewProductCards.Input input(long supplyId, SupplyDetails d, CardGroup g, String own) {
        Map<String, SupplyLine> byKey = lines.findBySupplyIdOrderByDocumentIdAscPositionNoAscIdAsc(supplyId).stream()
                .collect(Collectors.toMap(SupplyLine::getSourceKey, Function.identity(), (a, b) -> a));
        String note = g.lines().stream().map(m -> byKey.get(m.line())).filter(Objects::nonNull)
                .map(l -> Stream.of(l.getTitleOriginal(), l.getTitleRu(), l.getVariantOriginal(), l.getVariantRu()).filter(x -> x != null && !x.isBlank())
                        .distinct().collect(Collectors.joining(" · "))).distinct().collect(Collectors.joining("\n"));
        String price = values.value(SupplyEdit.CARD_PRICE, g, d);
        String category = values.value(SupplyEdit.CARD_CATEGORY, g, d);
        return new NewProductCards.Input(own, values.value(SupplyEdit.CARD_TITLE, g, d), values.value(SupplyEdit.CARD_BRAND, g, d),
                category.isEmpty() ? null : category, g.lines().stream().map(Member::variant).filter(Objects::nonNull).distinct().toList(),
                price.isEmpty() ? null : new java.math.BigDecimal(price).longValue(), note);
    }

    private void take(long supplyId, String key, Work w, AiJobDto j) {
        if (j.status().active()) {
            return;
        }
        Optional<CardAnswer> offer = j.status() == JobStatus.DONE && j.answer() != null
                ? cards.parse(j.answer(), promptKey(supplyId, key)).map(c -> json.read(json.write(c), CardAnswer.class)) : Optional.empty();
        if (offer.isEmpty()) {
            String why = switch (j.status()) {
                case DONE, BAD_ANSWER -> "ответ ИИ не удалось прочитать";
                case CANCELED -> "остановлено";
                case EMPTY -> "ИИ вернул пустой ответ";
                default -> SupplyDraftReasons.of(j.errorCode());
            };
            quietly(supplyId, key, w, x -> x.failed(why));
            return;
        }
        commands.system(supplyId, "card:" + supplyId + ":" + key + ":" + w.job(), "CARD_READY", s -> {
            SupplyDetails d = details(s);
            if (!w.equals(d.cards().works().get(key))) {
                return Outcome.same();
            }
            write(s, d, key, w.done(offer.get()));
            return Outcome.of(SupplyChange.note(d.cards().group(key).map(CardGroup::title).orElse(null)));
        });
        outcomes.settle(List.of(w.job()), List.of());
    }

    /** The screen sees it by the revision of the reading; nobody's version becomes old because of it. */
    private void quietly(long supplyId, String key, Work seen, UnaryOperator<Work> next) {
        tx.executeWithoutResult(t -> supplies.lockById(supplyId).ifPresent(s -> {
            SupplyDetails d = details(s);
            if (seen.equals(d.cards().works().get(key))) {
                write(s, d, key, next.apply(seen));
                s.readingMoved();
                supplies.save(s);
            }
        }));
    }

    private void write(Supply s, SupplyDetails d, String key, Work w) {
        projection.headline(s, d.cards(d.cards().put(key, w)), null, s.getSupplierId());
    }

    private SupplyDetails details(Supply s) {
        return json.read(s.getDetails(), SupplyDetails.class);
    }

    /** The name of the card inside the prompt and the answer: «p» and 8 hexadecimal digits. */
    static String promptKey(long supplyId, String key) {
        return "p" + HexFormat.of().formatHex(SupplyJson.sha256(supplyId + "|" + key)).substring(0, 8);
    }
}
