package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.app.AiJobDto;
import com.maxsolch.shop.ai.app.AiJobs;
import com.maxsolch.shop.ai.app.AiOutcome;
import com.maxsolch.shop.ai.app.AiServerJobs;
import com.maxsolch.shop.ai.domain.JobStatus;
import com.maxsolch.shop.catalog.app.NewCardLock;
import com.maxsolch.shop.catalog.app.ProcurementCards;
import com.maxsolch.shop.catalog.app.ProcurementCards.NewCard;
import com.maxsolch.shop.catalog.app.ProductPhotoImport;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.error.ErrorCode;
import com.maxsolch.shop.platform.jobs.DbLocks;
import com.maxsolch.shop.platform.security.AdminAccess;
import com.maxsolch.shop.platform.security.AuthPrincipal;
import com.maxsolch.shop.platform.security.Role;
import com.maxsolch.shop.procurement.app.SupplyCardDesk.CardsCommand;
import com.maxsolch.shop.procurement.app.SupplyEdits.EditCommand;
import com.maxsolch.shop.procurement.app.SupplyEdits.NewLine;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPosition;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.infra.SupplyRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The checked order becomes an expected one once, its new goods become hidden cards once, and it goes back while nothing stands on it. */
class SupplyFixingIT extends AbstractMysqlIT {

    private static final long FINANCE = 8_300_001L;
    private static final long OTHER = 8_300_002L;
    private static final java.util.concurrent.atomic.AtomicLong JOB = new java.util.concurrent.atomic.AtomicLong(88_001);

    @Autowired
    Supplies supplies;
    @Autowired
    SupplyEdits edits;
    @Autowired
    SupplyQueries queries;
    @Autowired
    SupplyFixing fixing;
    @Autowired
    SupplyCardDesk desk;
    @Autowired
    SupplyCardWork work;
    @Autowired
    SupplyCardFilling filling;
    @Autowired
    SupplyRepository repository;
    @Autowired
    ProcurementCards cards;
    @Autowired
    NewCardLock cardLock;
    @MockitoBean
    AiServerJobs jobs;
    @MockitoBean
    AiOutcome outcomes;
    @MockitoBean
    AdminAccess rights;
    @MockitoBean
    ProductPhotoImport photos;

    private String prompt;

    @BeforeEach
    void setUp() {
        when(rights.canSeeFinance(anyLong())).thenAnswer(c -> c.<Long>getArgument(0) == FINANCE);
        when(jobs.start(anyLong(), any(), any())).thenAnswer(c -> {
            prompt = c.<AiJobs.CreateJob>getArgument(1).prompt();
            return JOB.incrementAndGet();
        });
        as(FINANCE);
    }

    @AfterEach
    void nobody() {
        SecurityContextHolder.clearContext();
    }

    private static void as(long admin) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new AuthPrincipal(admin, Role.ADMIN), null, List.of()));
    }

    private static UUID key() {
        return UUID.randomUUID();
    }

    private static void refused(ErrorCode with, ThrowingCallable what) {
        assertThat(catchThrowable(what)).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.errorCode()).isEqualTo(with));
    }

    private static String model() {
        return "QX" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }

    private static long id(SupplyView v) {
        return Long.parseLong(v.id());
    }

    private SupplyView now(SupplyView v) {
        return queries.one(id(v));
    }

    private static SupplyPosition line(SupplyView v) {
        return v.orders().getFirst().positions().getFirst();
    }

    private SupplyView set(SupplyView seen, SupplyEdit field, String target, String value, String expected) {
        edits.edit(id(seen), key(), seen.version(), new EditCommand(field, target, value, expected));
        return now(seen);
    }

    /** Three units of goods the shop has not, everything about them said. */
    private SupplyView ready(String title) {
        SupplyView v = queries.one(Long.parseLong(supplies.byHand(key(), new NewLine(null, title, "Black", "3", null, null)).id()));
        v = set(v, SupplyEdit.PRODUCT, line(v).id(), "NEW", "");
        v = set(v, SupplyEdit.CURRENCY, v.orders().getFirst().id(), "UAH", v.orders().getFirst().fields().get(SupplyEdit.CURRENCY));
        v = set(v, SupplyEdit.UNIT, line(v).id(), "496.62", "");
        v = set(v, SupplyEdit.TOTAL, v.orders().getFirst().id(), "1489.86", "");
        v = set(v, SupplyEdit.FREIGHT, "supply", "FREE", "");
        assertThat(v.blockers()).isEmpty();
        return v;
    }

    private Map<String, Object> batch(SupplyView v) {
        return jdbc.queryForMap("SELECT b.* FROM preorder_batches b JOIN supplies s ON s.batch_id = b.id WHERE s.id = ?", id(v));
    }

    private long batchId(SupplyView v) {
        return ((Number) batch(v).get("id")).longValue();
    }

    @Test
    void theBatchHasTheNumberOfTheSupplyOrAFreeOneWhenItIsTaken() {
        SupplyView v = ready(model());
        jdbc.update("INSERT IGNORE INTO preorder_batches (id, title) VALUES (?, 'из старой версии')", id(v));
        fixing.fix(id(v), key(), v.version());
        assertThat(batchId(v)).isNotEqualTo(id(v));

        long far = 7_000_000 + id(v);
        jdbc.update("ALTER TABLE supplies AUTO_INCREMENT = " + far);
        SupplyView free = ready(model());
        fixing.fix(id(free), key(), free.version());
        assertThat(batchId(free)).isEqualTo(id(free));
    }

    private String phase(SupplyView v) {
        return jdbc.queryForObject("SELECT phase FROM supplies WHERE id = ?", String.class, id(v));
    }

    private List<String> productsOf(SupplyView v) {
        return jdbc.queryForList("SELECT BIN_TO_UUID(product_id) FROM supply_lines WHERE supply_id = ? AND line_state = 'ACTIVE' ORDER BY id", String.class, id(v));
    }

    private int cardsLike(String model) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE title LIKE ?", Integer.class, "%" + model + "%");
    }

    private int events(SupplyView v, String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM supply_events WHERE supply_id = ? AND event_type = ?", Integer.class, id(v), type);
    }

    @Test
    void theCheckedOrderIsExpectedAndItsNewGoodsAreHiddenCardsWithoutUnits() {
        String model = model();
        SupplyView v = ready(model);
        UUID k = key();

        SupplyMutation m = fixing.fix(id(v), k, v.version());
        assertThat(m.warnings()).isEmpty();
        assertThat(fixing.fix(id(v), k, v.version())).isEqualTo(m);

        assertThat(phase(v)).isEqualTo("FIXED");
        assertThat(events(v, "FIX")).isEqualTo(1);
        assertThat(cardsLike(model)).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT active, stock FROM products WHERE id = UUID_TO_BIN(?)", productsOf(v).getFirst()))
                .containsEntry("active", false).containsEntry("stock", 0);
        assertThat(batch(v)).containsEntry("status", "ORDERED").containsEntry("currency", "UAH").containsEntry("cost_allocation", "MANUAL")
                .containsEntry("preorder_open", false);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM preorder_batch_items WHERE batch_id = ?", Integer.class, batchId(v))).isZero();
        SupplyView after = now(v);
        refused(SupplyError.WRONG_PHASE, () -> fixing.fix(id(after), key(), after.version()));
    }

    @Test
    void anUncheckedOrderIsNotFixedAndLeavesNothing() {
        String model = model();
        SupplyView v = queries.one(Long.parseLong(supplies.byHand(key(), new NewLine(null, model, "Black", "3", null, null)).id()));

        refused(SupplyError.OPEN_QUESTIONS, () -> fixing.fix(id(v), key(), v.version()));

        assertThat(now(v).version()).isEqualTo(v.version());
        assertThat(cardsLike(model)).isZero();
        assertThat(jdbc.queryForObject("SELECT batch_id FROM supplies WHERE id = ?", Long.class, id(v))).isNull();
    }

    @Test
    void theSameNewGoodsFixedInTwoOrdersAtOnceMakeOneCard() throws Exception {
        String model = model();
        SupplyView a = ready(model);
        SupplyView b = ready(model);

        List<Object> both = atOnce(List.of(() -> fixing.fix(id(a), key(), a.version()), () -> fixing.fix(id(b), key(), b.version())));

        assertThat(cardsLike(model)).isEqualTo(1);
        assertThat(List.of(phase(a), phase(b))).containsExactlyInAnyOrder("FIXED", "REVIEW");
        assertThat(both).as("the later one finds the card of the first and asks about it").filteredOn(x -> x instanceof SupplyMutation m
                && m.warnings().equals(List.of("CATALOG_CHANGED"))).hasSize(1);
    }

    @Test
    void aCardThatAppearedMeanwhileBringsTheOrderBackToTheCheck() {
        String model = model();
        SupplyView v = ready(model);
        try (DbLocks.Held held = cardLock.take()) {
            cards.create(new NewCard(model + " Black", null, null, null, 0));
        }

        assertThat(fixing.fix(id(v), key(), v.version()).warnings()).containsExactly("CATALOG_CHANGED");
        assertThat(phase(v)).isEqualTo("REVIEW");
        assertThat(now(v).blockers()).isNotEmpty();
        assertThat(cardsLike(model)).isEqualTo(1);
        refused(SupplyError.OPEN_QUESTIONS, () -> fixing.fix(id(v), key(), now(v).version()));
    }

    private List<Object> atOnce(List<Callable<Object>> what) throws Exception {
        List<Object> out = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(what.size())) {
            List<Future<Object>> all = what.stream().map(c -> pool.submit(() -> {
                as(FINANCE);
                try {
                    return c.call();
                } catch (DomainException e) {
                    return e;
                }
            })).toList();
            for (Future<Object> f : all) {
                out.add(f.get());
            }
        }
        return out;
    }

    @Test
    void anOrderTakenBackIsFixedAgainOnTheSameCardsAndTheSameBatch() {
        String model = model();
        SupplyView v = ready(model);
        fixing.fix(id(v), key(), v.version());
        List<String> made = productsOf(v);
        SupplyView fixed = now(v);

        refused(SupplyError.REASON_REQUIRED, () -> fixing.reopen(id(v), key(), fixed.version(), " "));
        as(OTHER);
        refused(SupplyError.NOT_OWNER, () -> fixing.reopen(id(v), key(), fixed.version(), "не то количество"));
        as(FINANCE);
        fixing.reopen(id(v), key(), fixed.version(), "не то количество");
        assertThat(phase(v)).isEqualTo("REVIEW");
        assertThat(batch(v)).containsEntry("status", "CANCELLED").containsEntry("cancel_reason", "не то количество");
        assertThat(productsOf(v)).isEqualTo(made);

        SupplyView again = set(now(v), SupplyEdit.QTY, line(now(v)).id(), "4", "3");
        again = set(again, SupplyEdit.TOTAL, again.orders().getFirst().id(), "1986.48", "1489.86");
        assertThat(fixing.fix(id(v), key(), again.version()).warnings()).isEmpty();
        assertThat(phase(v)).isEqualTo("FIXED");
        assertThat(productsOf(v)).isEqualTo(made);
        assertThat(cardsLike(model)).isEqualTo(1);
        assertThat(batch(v)).containsEntry("status", "ORDERED").containsEntry("cancelled_at", null).containsEntry("cancel_reason", null);
    }

    @Test
    void anOrderSomethingStandsOnIsNotTakenBack() {
        SupplyView box = ready(model());
        fixing.fix(id(box), key(), box.version());
        jdbc.update("INSERT INTO supply_boxes (supply_id, box_no, state, counted_by, counts, discrepancies) VALUES (?, 1, 'VOID', ?, '{}', '{}')", id(box), FINANCE);
        refused(SupplyError.HAS_DEPENDENCIES, () -> fixing.reopen(id(box), key(), now(box).version(), "ошибка"));

        SupplyView paid = ready(model());
        fixing.fix(id(paid), key(), paid.version());
        jdbc.update("INSERT INTO batch_expenses (batch_id, kind, amount_minor, currency) VALUES (?, 'FREIGHT', 96000, 'UAH')", batchId(paid));
        refused(SupplyError.HAS_DEPENDENCIES, () -> fixing.reopen(id(paid), key(), now(paid).version(), "ошибка"));

        SupplyView old = ready(model());
        fixing.fix(id(old), key(), old.version());
        jdbc.update("UPDATE supplies SET details = JSON_SET(details, '$.legacy', TRUE) WHERE id = ?", id(old));
        refused(SupplyError.HAS_DEPENDENCIES, () -> fixing.reopen(id(old), key(), now(old).version(), "ошибка"));

        SupplyView draft = ready(model());
        refused(SupplyError.WRONG_PHASE, () -> fixing.reopen(id(draft), key(), draft.version(), "ошибка"));
    }

    @Test
    void whatTheAiPreparesAfterwardsComesIntoTheCardAndEveryPictureOnce() {
        String model = model();
        SupplyView v = ready(model);
        desk.generate(id(v), key(), v.version(), new CardsCommand(List.of(v.cards().getFirst().key()), Set.of()));
        v = now(v);
        work.advance(id(v));
        fixing.fix(id(v), key(), v.version());
        String product = productsOf(v).getFirst();
        filling.fill(id(v));
        assertThat(description(product)).isNull();

        answers("Текст от ИИ");
        work.advance(id(v));
        filling.fill(id(v));
        long version = now(v).version();
        assertThat(description(product)).isEqualTo("Текст от ИИ");
        when(photos.importPhoto(anyString(), eq("https://a.example/1.png"))).thenThrow(new IllegalStateException("no answer"));
        filling.loadPhotos(id(v));
        filling.loadPhotos(id(v));

        verify(photos, times(3)).importPhoto(product, "https://a.example/1.png");
        verify(photos, times(1)).importPhoto(product, "https://a.example/2.png");
        verify(photos, times(1)).importPhoto(product, "https://a.example/3.png");
        verify(photos, times(0)).importPhoto(product, "https://a.example/4.png");
        assertThat(repository.withBusyCards()).doesNotContain(id(v));
        assertThat(now(v).version()).isEqualTo(version);
    }

    @Test
    void whatAPersonWroteInTheCardMeanwhileStays() {
        SupplyView v = ready(model());
        desk.generate(id(v), key(), v.version(), new CardsCommand(List.of(v.cards().getFirst().key()), Set.of()));
        v = now(v);
        work.advance(id(v));
        fixing.fix(id(v), key(), v.version());
        String product = productsOf(v).getFirst();
        jdbc.update("UPDATE products SET description = 'Своё' WHERE id = UUID_TO_BIN(?)", product);

        answers("Текст от ИИ");
        work.advance(id(v));
        filling.fill(id(v));

        assertThat(description(product)).isEqualTo("Своё");
    }

    @Test
    void aNameTheShopAlreadyHasIsNotGivenToANewCard() {
        SupplyView first = ready(model());
        fixing.fix(id(first), key(), first.version());
        String taken = jdbc.queryForObject("SELECT title FROM products WHERE id = UUID_TO_BIN(?)", String.class, productsOf(first).getFirst());

        SupplyView v = ready(model());
        SupplyView named = set(v, SupplyEdit.CARD_TITLE, v.cards().getFirst().key(), taken, v.cards().getFirst().values().get(SupplyEdit.CARD_TITLE));
        assertThat(named.cards().getFirst().sameTitle()).isTrue();
        refused(SupplyError.SAME_TITLE, () -> fixing.fix(id(named), key(), named.version()));
        assertThat(phase(named)).isEqualTo("REVIEW");

        SupplyView other = set(named, SupplyEdit.CARD_TITLE, named.cards().getFirst().key(), taken + " II", taken);
        fixing.fix(id(other), key(), other.version());
        assertThat(phase(other)).isEqualTo("FIXED");
    }

    @Test
    void anUploadedPictureIsPutIntoTheCardAsItIs() {
        String own = "products/" + UUID.randomUUID() + "/front.png";
        SupplyView v = ready(model());
        v = set(v, SupplyEdit.CARD_PHOTOS, v.cards().getFirst().key(), own + "\nhttps://a.example/1.png", "");
        work.advance(id(v));
        answers("Текст");
        work.advance(id(v));
        fixing.fix(id(v), key(), now(v).version());
        String product = productsOf(v).getFirst();
        filling.fill(id(v));
        filling.loadPhotos(id(v));

        verify(photos).attach(product, own);
        verify(photos, times(1)).importPhoto(anyString(), anyString());
        verify(photos).importPhoto(product, "https://a.example/1.png");
        SupplyView other = ready(model());
        refused(SupplyError.VALIDATION, () -> set(other, SupplyEdit.CARD_PHOTOS, other.cards().getFirst().key(), "chat/" + UUID.randomUUID() + "/a.png", ""));
    }

    private String description(String product) {
        return jdbc.queryForObject("SELECT description FROM products WHERE id = UUID_TO_BIN(?)", String.class, product);
    }

    private void answers(String text) {
        Matcher m = Pattern.compile("(?s).*\"(p[0-9a-f]{8})\"\\s*:").matcher(prompt);
        assertThat(m.find()).isTrue();
        AiJobDto j = mock(AiJobDto.class);
        when(j.status()).thenReturn(JobStatus.DONE);
        when(j.answer()).thenReturn("""
                {"%s": {"brand": "ZQ", "title": {"ru": "Имя"}, "description": {"ru": "%s"}, "photos": ["https://a.example/1.png", "https://a.example/2.png",
                "https://a.example/3.png", "https://a.example/4.png"], "sources": ["https://a.example"]}}
                """.formatted(m.group(1), text));
        when(jobs.read(anyLong(), anyLong())).thenReturn(Optional.of(j));
    }
}
