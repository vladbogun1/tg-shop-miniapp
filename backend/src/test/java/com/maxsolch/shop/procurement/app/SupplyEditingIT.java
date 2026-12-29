package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.app.AiDocumentReads;
import com.maxsolch.shop.ai.app.AiDocumentReads.Outcome;
import com.maxsolch.shop.ai.app.AiDocumentReads.State;
import com.maxsolch.shop.ai.app.AiPictures;
import com.maxsolch.shop.ai.domain.AiError;
import com.maxsolch.shop.ai.domain.AiFile;
import com.maxsolch.shop.ai.infra.AiFileRepository;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminAccess;
import com.maxsolch.shop.platform.security.AuthPrincipal;
import com.maxsolch.shop.platform.security.Role;
import com.maxsolch.shop.procurement.app.SupplyDocuments.ReadingAction;
import com.maxsolch.shop.procurement.app.SupplyDocuments.ReadingCommand;
import com.maxsolch.shop.procurement.app.SupplyEdits.AnswerCommand;
import com.maxsolch.shop.procurement.app.SupplyEdits.EditCommand;
import com.maxsolch.shop.procurement.app.SupplyEdits.NewLine;
import com.maxsolch.shop.procurement.app.SupplyList.SupplyFilter;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyAsk;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyCard;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyOrder;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPageView;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPosition;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyRestart;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.NbuRates;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyGroup;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.domain.SupplyStep;
import com.maxsolch.shop.procurement.domain.SupplyTask;
import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.ReviewInput.Known;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Blocker;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/** A draft of a supply under several hands: nothing is lost, nothing is done twice, what we pay is not told to others. */
class SupplyEditingIT extends AbstractMysqlIT {

    private static final long OWNER = 8_100_001L;
    private static final long FINANCE = 8_100_002L;
    private static final long OTHER = 8_100_003L;

    @Autowired
    Supplies supplies;
    @Autowired
    SupplyEdits edits;
    @Autowired
    SupplyRestarting restarting;
    @Autowired
    SupplyDocuments documents;
    @Autowired
    SupplyQueries queries;
    @Autowired
    SupplyList list;
    @Autowired
    SupplyExport export;
    @Autowired
    SupplyHistory history;
    @Autowired
    SupplyComparing comparing;
    @Autowired
    SupplyReading reading;
    @Autowired
    SupplyReadingEnd ended;
    @Autowired
    AiFileRepository files;
    @MockitoBean
    AiDocumentReads ai;
    @MockitoBean
    AiPictures pictures;
    @MockitoBean
    AdminAccess rights;
    @MockitoBean
    NbuRates bank;

    private String qtyOnPicture = "2";
    private boolean aiOff;
    private final Map<Long, Long> fileOfLook = new HashMap<>();
    private long looks;

    @BeforeEach
    void setUp() {
        when(rights.canSeeFinance(anyLong())).thenAnswer(c -> c.<Long>getArgument(0) == FINANCE);
        when(bank.rate(any(), any())).thenReturn(new BigDecimal("6.10"));
        when(pictures.sizes(any())).thenAnswer(c -> {
            Map<Long, AiPictures.Pixels> out = new HashMap<>();
            c.<Collection<Long>>getArgument(0).forEach(id -> out.put(id, new AiPictures.Pixels(1170, 2532)));
            return out;
        });
        when(ai.start(anyLong(), any())).thenAnswer(c -> {
            if (aiOff) {
                throw new DomainException.Conflict(AiError.DISABLED);
            }
            AiDocumentReads.Look l = c.getArgument(1);
            fileOfLook.put(++looks, l.parts().getFirst().fileId());
            return looks;
        });
        when(ai.outcome(anyLong(), anyLong())).thenAnswer(c -> new Outcome(State.DONE, """
                {"pages": [{"pageId": "p%d", "visibleItemCount": 1, "blocks": [{"kind": "ITEM", "raw": "x", "bbox": [0, 100, 1000, 200],
                  "title": "ATTACK SHARK X11", "variant": "white", "qty": "%s", "unitPrice": "123.45", "currency": "CNY"}], "unresolved": []}]}
                """.formatted(fileOfLook.get(c.<Long>getArgument(0)), qtyOnPicture), null, null));
        as(OWNER);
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

    private static void refused(SupplyError with, ThrowingCallable what) {
        assertThat(catchThrowable(what)).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.errorCode()).isEqualTo(with));
    }

    private long picture() {
        String name = UUID.randomUUID().toString();
        return files.save(AiFile.of(OWNER, name, "a.png", "it/" + name, "image/png", 3, null, name.replace("-", "").repeat(2), Instant.now())).getId();
    }

    private SupplyView byHand(String title) {
        return queries.one(Long.parseLong(supplies.byHand(key(), new NewLine(null, title, "Black", "3", null, null)).id()));
    }

    /** Created from one picture and read to the end. */
    private SupplyView read(long fileId) {
        long id = Long.parseLong(supplies.fromPictures(key(), List.of(fileId)).id());
        readToTheEnd(id);
        rateArrives(id);
        return queries.one(id);
    }

    /** The bank is asked in the background after the commit; its answer is one more version. */
    private void rateArrives(long id) {
        for (int i = 0; i < 200; i++) {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM supply_events WHERE supply_id = ? AND event_type = 'RATE'", Integer.class, id) > 0) {
                return;
            }
            java.util.concurrent.locks.LockSupport.parkNanos(50_000_000);
        }
        throw new AssertionError("no rate");
    }

    private void readToTheEnd(long id) {
        long document = Long.parseLong(queries.one(id).orders().getFirst().id());
        for (int i = 0; i < 10 && !reading.advance(document); i++) {
            assertThat(i).isLessThan(9);
        }
        ended.take(document);
    }

    private static SupplyPosition line(SupplyView v) {
        return v.orders().stream().map(SupplyOrder::positions).flatMap(List::stream).findFirst().orElseThrow();
    }

    private SupplyMutation set(SupplyView seen, SupplyEdit field, String target, String value, String expected) {
        return edits.edit(Long.parseLong(seen.id()), key(), seen.version(), new EditCommand(field, target, value, expected));
    }

    private int eventsOf(SupplyView v) {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) FROM supply_events WHERE supply_id = ?", Integer.class, v.id()));
    }

    @Test
    void theSecondTabIsToldWhoChangedWhatAndLosesNothing() {
        SupplyView seen = byHand("Mouse A");
        String id = line(seen).id();
        set(seen, SupplyEdit.QTY, id, "5", "3");

        Throwable late = catchThrowable(() -> set(seen, SupplyEdit.QTY, id, "7", "3"));
        assertThat(late).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.errorCode()).isEqualTo(SupplyError.VERSION_CONFLICT));

        SupplyView now = queries.one(Long.parseLong(seen.id()));
        assertThat(line(now).qty()).isEqualTo(5);
        refused(SupplyError.VALUE_CHANGED, () -> set(now, SupplyEdit.QTY, id, "7", "3"));
        set(now, SupplyEdit.QTY, id, "7", "5");
        assertThat(line(queries.one(Long.parseLong(seen.id()))).qty()).isEqualTo(7);
    }

    @Test
    void aRepeatOfACommandAnswersTheSameAndDoesNothing() {
        UUID create = key();
        NewLine first = new NewLine(null, "Mouse B", null, "1", null, null);
        SupplyMutation made = supplies.byHand(create, first);
        assertThat(supplies.byHand(create, first)).isEqualTo(made);

        long id = Long.parseLong(made.id());
        UUID add = key();
        NewLine second = new NewLine(null, "Mouse C", null, "2", null, null);
        SupplyMutation added = edits.addLine(id, add, made.version(), second);
        assertThat(edits.addLine(id, add, made.version(), second)).isEqualTo(added);
        assertThat(queries.one(id).sums().lines()).isEqualTo(2);
        refused(SupplyError.IDEMPOTENCY_REUSED, () -> edits.addLine(id, add, made.version(), first));
        refused(SupplyError.KEY_REQUIRED, () -> edits.addLine(id, null, added.version(), first));
        refused(SupplyError.VERSION_REQUIRED, () -> edits.addLine(id, key(), null, first));
    }

    @Test
    void sixPressesAtOnceMakeOneSupplyAndOneEdit() throws Exception {
        UUID create = key();
        NewLine first = new NewLine(null, "Mouse D", null, "1", null, null);
        List<SupplyMutation> made = atOnce(6, () -> supplies.byHand(create, first));
        assertThat(made).hasSize(6).containsOnly(made.getFirst());

        SupplyView seen = queries.one(Long.parseLong(made.getFirst().id()));
        UUID edit = key();
        EditCommand to9 = new EditCommand(SupplyEdit.QTY, line(seen).id(), "9", "1");
        assertThat(atOnce(6, () -> edits.edit(Long.parseLong(seen.id()), edit, seen.version(), to9))).hasSize(6)
                .allSatisfy(m -> assertThat(m.version()).isEqualTo(seen.version() + 1));
        assertThat(eventsOf(seen)).isEqualTo(2);
    }

    private static <T> List<T> atOnce(int n, java.util.concurrent.Callable<T> what) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(n)) {
            List<Future<T>> all = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                all.add(pool.submit(() -> {
                    as(OWNER);
                    go.await();
                    return what.call();
                }));
            }
            go.countDown();
            List<T> out = new ArrayList<>();
            for (Future<T> f : all) {
                out.add(f.get());
            }
            return out;
        }
    }

    @Test
    void anotherAdminSeesTheSupplyWithoutWhatWePayAndChangesNothing() {
        SupplyView mine = read(picture());
        as(OTHER);
        SupplyView theirs = queries.one(Long.parseLong(mine.id()));
        assertThat(theirs.mayEdit()).isFalse();
        refused(SupplyError.NOT_OWNER, () -> set(theirs, SupplyEdit.QTY, line(theirs).id(), "7", "2"));
        refused(SupplyError.NOT_OWNER, () -> supplies.delete(Long.parseLong(mine.id()), key(), theirs.version()));
    }

    @Test
    void whatWePayIsShownAndChangedOnlyWithTheFinanceRight() {
        SupplyView mine = read(picture());
        long id = Long.parseLong(mine.id());
        long document = Long.parseLong(mine.orders().getFirst().id());
        SupplyPosition l = line(mine);
        assertThat(l.price()).isNull();
        assertThat(l.fields()).containsKey(SupplyEdit.QTY).doesNotContainKey(SupplyEdit.UNIT);
        assertThat(mine.orders().getFirst().money()).isNull();
        assertThat(mine.sums().costUahMinor()).isNull();
        assertThat(mine.rates()).isEmpty();
        assertThat(mine.toString()).doesNotContain("123.45").doesNotContain("12345");
        refused(SupplyError.FINANCE_ONLY, () -> set(mine, SupplyEdit.UNIT, l.id(), "1", "123.45"));
        refused(SupplyError.FINANCE_ONLY, () -> set(mine, SupplyEdit.RATE, "CNY", "6", ""));
        refused(SupplyError.FINANCE_ONLY, () -> documents.original(id, document, 1, 800));

        as(FINANCE);
        SupplyView full = queries.one(id);
        assertThat(line(full).price().unitMinor()).isEqualTo(12345);
        assertThat(line(full).places()).isNotEmpty();
        set(full, SupplyEdit.UNIT, l.id(), "90.50", "123.45");
        SupplyView after = queries.one(id);
        assertThat(line(after).price().unitMinor()).isEqualTo(9050);

        as(OWNER);
        assertThat(history.page(id, null).items().getFirst()).satisfies(e -> {
            assertThat(e.said()).allSatisfy(w -> assertThat(w.hidden() && w.becomes() == null).isTrue());
            assertThat(e.reversible()).isFalse();
        });
        refused(SupplyError.FINANCE_ONLY, () -> edits.undo(id, key(), after.version(), Long.parseLong(history.page(id, null).items().getFirst().id())));
    }

    @Test
    void aReadLineIsNotTrustedUntilAPersonHasLookedAtIt() {
        SupplyView mine = read(picture());
        assertThat(mine.phase()).isEqualTo(Supply.Phase.REVIEW);
        assertThat(mine.nextAction()).isNotIn(SupplyStep.FIX, SupplyStep.WAIT_READING);
        assertThat(mine.blockers()).isNotEmpty();
        assertThat(line(mine).link()).isNotEqualTo(SupplyLine.Link.CHOSEN);

        as(FINANCE);
        long id = Long.parseLong(mine.id());
        SupplyView v = queries.one(id);
        assertThat(v.rates()).containsEntry("CNY", "6.1");
        assertThat(line(v).price().netUahMinor()).isEqualTo(150_609);
    }

    @Test
    void anUndoGivesBackTheFormerValueUnlessItWasChangedFurther() {
        SupplyView v = byHand("Mouse E");
        long id = Long.parseLong(v.id());
        set(v, SupplyEdit.QTY, line(v).id(), "5", "3");
        long event = Long.parseLong(history.page(id, null).items().getFirst().id());
        edits.undo(id, key(), v.version() + 1, event);
        assertThat(line(queries.one(id)).qty()).isEqualTo(3);

        set(queries.one(id), SupplyEdit.QTY, line(v).id(), "6", "3");
        refused(SupplyError.HAS_DEPENDENCIES, () -> edits.undo(id, key(), queries.one(id).version(), event));
    }

    @Test
    void aQuestionPutAsideCanBeAskedAgain() {
        SupplyView v = byHand("Mouse G");
        long id = Long.parseLong(v.id());
        SupplyAsk asked = v.questions().stream().filter(q -> q.field() == Field.PRODUCT).findFirst().orElseThrow();
        edits.answer(id, key(), v.version(), new AnswerCommand(asked.id(), asked.fingerprint(), Facts.UNKNOWN));
        SupplyView later = queries.one(id);
        assertThat(later.aside()).isTrue();
        assertThat(later.questions()).noneMatch(q -> q.id().equals(asked.id()));
        assertThat(later.blockers()).contains(Blocker.DEFERRED);

        edits.askAgain(id, key(), later.version());
        SupplyView again = queries.one(id);
        assertThat(again.aside()).isFalse();
        assertThat(again.questions()).anyMatch(q -> q.id().equals(asked.id()));
    }

    @Test
    void aProductIsChosenFromTheCatalogOnly() {
        SupplyView v = byHand("Mouse F");
        String id = line(v).id();
        refused(SupplyError.PRODUCT_GONE, () -> set(v, SupplyEdit.PRODUCT, id, Known.key(UUID.randomUUID(), null), ""));
        Product p = product(120_000);
        String value = Known.key(UUID.fromString(id(p)), null);
        set(v, SupplyEdit.PRODUCT, id, value, "");
        SupplyPosition l = line(queries.one(Long.parseLong(v.id())));
        assertThat(l.link()).isEqualTo(SupplyLine.Link.CHOSEN);
        assertThat(l.card().title()).isEqualTo(p.getTitle());
        assertThat(l.fields()).containsEntry(SupplyEdit.PRODUCT, value);
    }

    @Test
    void theSamePicturesLeadToTheSameSupplyAndAPictureServesOnlyOne() {
        long a = picture();
        long b = picture();
        SupplyMutation made = supplies.fromPictures(key(), List.of(a, b));
        SupplyMutation again = supplies.fromPictures(key(), List.of(b, a));
        assertThat(again.id()).isEqualTo(made.id());
        assertThat(again.changed()).isFalse();
        refused(SupplyError.FILE_USED, () -> supplies.fromPictures(key(), List.of(a)));

        long id = Long.parseLong(made.id());
        assertThat(documents.add(id, key(), made.version(), List.of(a)).changed()).isFalse();
        assertThat(documents.add(id, key(), made.version(), List.of(picture())).changed()).isTrue();
        assertThat(queries.one(id).orders()).hasSize(2);
        assertThat(queries.one(id).nextAction()).isEqualTo(SupplyStep.WAIT_READING);
    }

    @Test
    void aDeletedDraftComesBackAsItWas() {
        SupplyView v = read(picture());
        long id = Long.parseLong(v.id());
        SupplyMutation gone = supplies.delete(id, key(), v.version());
        refused(SupplyError.NOT_FOUND, () -> set(v, SupplyEdit.QTY, line(v).id(), "7", "2"));
        assertThat(list.page(new SupplyFilter(null, null, null, null, null)).items()).noneMatch(c -> c.id().equals(v.id()));
        assertThat(list.page(new SupplyFilter(null, SupplyGroup.OFF, null, null, null)).items()).anyMatch(c -> c.id().equals(v.id()));

        supplies.restore(id, key(), gone.version());
        SupplyView back = queries.one(id);
        assertThat(back.deleted()).isFalse();
        assertThat(back.orders()).usingRecursiveComparison().isEqualTo(v.orders());
        assertThat(list.page(new SupplyFilter("SHARK X11", null, null, null, 100)).items()).anyMatch(c -> c.id().equals(v.id()));
    }

    @Test
    void theListSaysWhatEachSupplyWaitsFor() {
        SupplyView v = read(picture());
        SupplyPageView first = list.page(new SupplyFilter(null, null, null, null, 1));
        SupplyCard card = first.waiting().stream().filter(c -> c.id().equals(v.id())).findFirst().orElseThrow();
        assertThat(card.asks().kind()).isEqualTo(SupplyTask.Kind.CHECK);
        assertThat(card.questions()).isEqualTo(v.questions().size());
        assertThat(card.products()).isPositive();
        assertThat(card.pictures()).hasSizeLessThanOrEqualTo(3);
        assertThat(card.shipment()).isNull();
        assertThat(first.tabs().waiting()).isEqualTo(first.waiting().size());
        assertThat(first.items()).hasSize(1);

        assertThat(list.page(new SupplyFilter("№" + v.id(), SupplyGroup.WAITING, null, null, null)).items()).extracting(SupplyCard::id).contains(v.id());
        assertThat(list.page(new SupplyFilter("№" + v.id(), SupplyGroup.ON_THE_WAY, null, null, null)).items()).isEmpty();
        assertThat(list.page(new SupplyFilter(null, null, null, v.id(), 1)).tabs()).isNull();
    }

    @Test
    void theTableHasARowForEachLineAndTellsWhatWePayOnlyToThoseWhoMaySee() {
        SupplyView v = read(picture());
        SupplyFilter mine = new SupplyFilter("№" + v.id(), null, null, null, null);
        set(v, SupplyEdit.QTY, line(v).id(), "7", "2");
        String[] blind = export.csv(mine).split("\r\n");
        assertThat(blind).hasSize(2);
        assertThat(blind[0]).doesNotContain("Закупка");
        assertThat(blind[1]).startsWith(v.id() + ";").contains(";Сверка заказа;").endsWith(";7;0;0");

        as(FINANCE);
        String[] whole = export.csv(mine).split("\r\n");
        assertThat(whole[0]).endsWith("Закупка за штуку, ₴;Закупка всего, ₴");
        assertThat(whole[1].split(";", -1)).hasSize(whole[0].split(";").length);
    }

    @Test
    void afterAReadingThatBroughtNothingTheNextOneIsTakenAtOnce() {
        aiOff = true;
        long id = Long.parseLong(supplies.fromPictures(key(), List.of(picture())).id());
        readToTheEnd(id);
        SupplyView empty = queries.one(id);
        assertThat(empty.sums().lines()).isZero();

        aiOff = false;
        documents.read(id, key(), empty.version(), new ReadingCommand(ReadingAction.START, empty.orders().getFirst().id()));
        readToTheEnd(id);
        SupplyView v = queries.one(id);
        assertThat(line(v).qty()).isEqualTo(2);
        assertThat(v.orders().getFirst().reading().compare()).isFalse();
    }

    @Test
    void aNewReadingWaitsForADecision() {
        SupplyView v = read(picture());
        long id = Long.parseLong(v.id());
        String document = v.orders().getFirst().id();
        qtyOnPicture = "4";
        documents.read(id, key(), v.version(), new ReadingCommand(ReadingAction.START, document));
        readToTheEnd(id);

        SupplyView waits = queries.one(id);
        assertThat(line(waits).qty()).isEqualTo(2);
        assertThat(waits.orders().getFirst().reading().compare()).isTrue();
        assertThat(comparing.compare(id, Long.parseLong(document)).differences()).singleElement()
                .satisfies(d -> assertThat(d.was() + ">" + d.becomes()).isEqualTo("2>4"));

        documents.read(id, key(), waits.version(), new ReadingCommand(ReadingAction.APPLY, document));
        SupplyView after = queries.one(id);
        assertThat(line(after).qty()).isEqualTo(4);
        assertThat(after.orders().getFirst().reading().compare()).isFalse();
    }

    @Test
    void aCheckBegunAnewForgetsEverythingSaidAndTheFormerOneCanBeBroughtBack() {
        SupplyView v = read(picture());
        as(FINANCE);
        long id = Long.parseLong(v.id());
        set(v, SupplyEdit.TITLE, null, "Mice of December", v.title());
        set(queries.one(id), SupplyEdit.QTY, line(v).id(), "7", "2");
        set(queries.one(id), SupplyEdit.UNIT, line(v).id(), "90.50", "123.45");
        edits.addLine(id, key(), queries.one(id).version(), new NewLine(null, "Mouse pad", null, "1", null, null));
        SupplyView before = queries.one(id);
        assertThat(before.restart()).isEqualTo(new SupplyRestart(true, true, 1, false));

        restarting.restart(id, key(), before.version());
        SupplyView clean = queries.one(id);
        assertThat(clean.title()).isEqualTo("Mice of December");
        assertThat(positions(clean)).singleElement().satisfies(l -> {
            assertThat(l.qty()).isEqualTo(2);
            assertThat(l.price().unitMinor()).isEqualTo(12345);
        });
        assertThat(clean.restart()).isEqualTo(new SupplyRestart(true, false, 0, true));

        // what was said meanwhile gives way to the former check as a whole
        set(clean, SupplyEdit.QTY, line(clean).id(), "4", "2");
        restarting.back(id, key(), queries.one(id).version());
        SupplyView again = queries.one(id);
        assertThat(positions(again)).hasSize(2);
        assertThat(line(again).qty()).isEqualTo(7);
        assertThat(line(again).price().unitMinor()).isEqualTo(9050);
        assertThat(again.restart().former()).isFalse();
        refused(SupplyError.NO_FORMER_CHECK, () -> restarting.back(id, key(), again.version()));
    }

    @Test
    void whoDoesNotSeeWhatWePayNeitherTakesItAwayNorBringsItBack() {
        SupplyView mine = read(picture());
        long id = Long.parseLong(mine.id());
        as(FINANCE);
        set(queries.one(id), SupplyEdit.UNIT, line(mine).id(), "90.50", "123.45");
        as(OWNER);
        set(queries.one(id), SupplyEdit.QTY, line(mine).id(), "7", "2");
        restarting.restart(id, key(), queries.one(id).version());
        assertThat(line(queries.one(id)).qty()).isEqualTo(2);
        assertThat(queries.one(id).restart()).isEqualTo(new SupplyRestart(true, false, 0, true));

        as(FINANCE);
        assertThat(line(queries.one(id)).price().unitMinor()).isEqualTo(9050);
        restarting.back(id, key(), queries.one(id).version());
        assertThat(line(queries.one(id)).qty()).isEqualTo(7);
        assertThat(line(queries.one(id)).price().unitMinor()).isEqualTo(9050);
        restarting.restart(id, key(), queries.one(id).version());
        assertThat(line(queries.one(id)).price().unitMinor()).isEqualTo(12345);

        as(OWNER);
        SupplyView theirs = queries.one(id);
        assertThat(theirs.restart().former()).isFalse();
        refused(SupplyError.NO_FORMER_CHECK, () -> restarting.back(id, key(), theirs.version()));
    }

    @Test
    void aCheckIsNotBegunAnewWithoutPictures() {
        SupplyView typed = byHand("Mouse R");
        assertThat(typed.restart().pictured()).isFalse();
        refused(SupplyError.NOTHING_TO_READ, () -> restarting.restart(Long.parseLong(typed.id()), key(), typed.version()));

        // pictures left out stay left out: there is nothing else here
        SupplyView v = read(picture());
        set(v, SupplyEdit.UPLOAD, v.orders().getFirst().id(), "SKIP", "");
        SupplyView skipped = queries.one(Long.parseLong(v.id()));
        assertThat(skipped.restart().pictured()).isFalse();
        refused(SupplyError.NOTHING_TO_READ, () -> restarting.restart(Long.parseLong(v.id()), key(), skipped.version()));
    }

    private static List<SupplyPosition> positions(SupplyView v) {
        return v.orders().stream().map(SupplyOrder::positions).flatMap(List::stream).toList();
    }
}
