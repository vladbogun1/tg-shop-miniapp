package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.app.AiJobDto;
import com.maxsolch.shop.ai.app.AiJobs;
import com.maxsolch.shop.ai.app.AiOutcome;
import com.maxsolch.shop.ai.app.AiServerJobs;
import com.maxsolch.shop.ai.domain.JobStatus;
import com.maxsolch.shop.catalog.app.NewCardLock;
import com.maxsolch.shop.catalog.app.ProcurementCards;
import com.maxsolch.shop.catalog.app.ProcurementCards.NewCard;
import com.maxsolch.shop.catalog.app.ProcurementCatalog;
import com.maxsolch.shop.catalog.domain.CatalogError;
import com.maxsolch.shop.catalog.domain.Product;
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
import com.maxsolch.shop.procurement.app.SupplySuppliers.SupplierCard;
import com.maxsolch.shop.procurement.app.SupplySuppliers.SupplierEdit;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyNewCard;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPosition;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.SupplyCards.Part;
import com.maxsolch.shop.procurement.domain.SupplyCards.State;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Goods the shop has not: which card they become, what the AI adds to it, and that two people never make the same card twice. */
class SupplyCardsIT extends AbstractMysqlIT {

    private static final long OWNER = 8_200_001L;
    private static final long FINANCE = 8_200_002L;
    private static final java.util.concurrent.atomic.AtomicLong JOB = new java.util.concurrent.atomic.AtomicLong(77_001);

    @Autowired
    Supplies supplies;
    @Autowired
    SupplyEdits edits;
    @Autowired
    SupplyQueries queries;
    @Autowired
    SupplyCardDesk desk;
    @Autowired
    SupplyCardWork work;
    @Autowired
    SupplyRepository repository;
    @Autowired
    SupplyCandidates candidates;
    @Autowired
    SupplyMemory memory;
    @Autowired
    SupplySuppliers sellers;
    @Autowired
    SupplyLineRepository lines;
    @Autowired
    ProcurementCards cards;
    @Autowired
    ProcurementCatalog catalog;
    @Autowired
    NewCardLock cardLock;
    @MockitoBean
    AiServerJobs jobs;
    @MockitoBean
    AiOutcome outcomes;
    @MockitoBean
    AdminAccess rights;

    private String prompt;

    @BeforeEach
    void setUp() {
        when(rights.canSeeFinance(anyLong())).thenAnswer(c -> c.<Long>getArgument(0) == FINANCE);
        when(jobs.start(anyLong(), any(), any())).thenAnswer(c -> {
            prompt = c.<AiJobs.CreateJob>getArgument(1).prompt();
            return JOB.incrementAndGet();
        });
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

    private static void refused(ErrorCode with, ThrowingCallable what) {
        assertThat(catchThrowable(what)).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.errorCode()).isEqualTo(with));
    }

    /** One line of goods the person said are new. */
    private SupplyView fresh(String title) {
        SupplyView v = queries.one(Long.parseLong(supplies.byHand(key(), new NewLine(null, title, "Black", "3", null, null)).id()));
        return set(v, SupplyEdit.PRODUCT, line(v).id(), "NEW", "");
    }

    private SupplyView set(SupplyView seen, SupplyEdit field, String target, String value, String expected) {
        edits.edit(Long.parseLong(seen.id()), key(), seen.version(), new EditCommand(field, target, value, expected));
        return now(seen);
    }

    private SupplyView now(SupplyView v) {
        return queries.one(Long.parseLong(v.id()));
    }

    private static SupplyPosition line(SupplyView v) {
        return v.orders().getFirst().positions().getFirst();
    }

    private static SupplyNewCard card(SupplyView v) {
        assertThat(v.cards()).hasSize(1);
        return v.cards().getFirst();
    }

    private SupplyView generate(SupplyView v, Part... parts) {
        desk.generate(Long.parseLong(v.id()), key(), v.version(), new CardsCommand(List.of(card(v).key()), Set.of(parts)));
        return now(v);
    }

    /** What the timer does, without the pause its lock keeps between two runs. */
    private void tick() {
        repository.withBusyCards().forEach(work::advance);
    }

    private void answers(JobStatus status, String title, String text) {
        Matcher m = Pattern.compile("(?s).*\"(p[0-9a-f]{8})\"\\s*:").matcher(prompt);
        assertThat(m.find()).isTrue();
        AiJobDto j = mock(AiJobDto.class);
        when(j.status()).thenReturn(status);
        when(j.answer()).thenReturn("""
                {"%s": {"brand": "ZQ", "title": {"ru": "%s"}, "description": {"ru": "%s"}, "photos": ["https://a.example/1.png"], "sources": ["https://a.example"]}}
                """.formatted(m.group(1), title, text));
        when(jobs.read(anyLong(), anyLong())).thenReturn(Optional.of(j));
    }

    @Test
    void theAiPreparesACardAndThePersonHasTheLastWord() {
        SupplyView v = fresh("ZQ7 Ultra");
        assertThat(card(v).missing()).contains(SupplyEdit.CARD_CATEGORY, SupplyEdit.CARD_PRICE, SupplyEdit.CARD_PHOTOS);
        v = set(v, SupplyEdit.CARD_TITLE, card(v).key(), "Моё имя", card(v).values().get(SupplyEdit.CARD_TITLE));
        v = generate(v);
        assertThat(card(v).state()).isEqualTo(State.WAITING);
        verify(jobs, never()).start(anyLong(), any(), any());

        tick();
        assertThat(card(now(v)).state()).isEqualTo(State.WORKING);
        assertThat(now(v).version()).isEqualTo(v.version());
        assertThat(prompt).contains("Моё имя", "ZQ7 Ultra");

        answers(JobStatus.DONE, "Имя от ИИ", "Текст");
        tick();
        v = now(v);
        assertThat(card(v).state()).isEqualTo(State.DONE);
        assertThat(card(v).values()).containsEntry(SupplyEdit.CARD_TITLE, "Моё имя").containsEntry(SupplyEdit.CARD_TEXT, "Текст")
                .containsEntry(SupplyEdit.CARD_BRAND, "ZQ").containsEntry(SupplyEdit.CARD_PHOTOS, "https://a.example/1.png");
        assertThat(card(v).offered()).containsEntry(SupplyEdit.CARD_TITLE, "Имя от ИИ");
        assertThat(card(v).typed()).containsExactly(SupplyEdit.CARD_TITLE);

        v = set(v, SupplyEdit.CARD_TITLE, card(v).key(), null, "Моё имя");
        assertThat(card(v).values()).containsEntry(SupplyEdit.CARD_TITLE, "Имя от ИИ");
    }

    @Test
    void theAiBeginsANewCardByItselfAndOnlyOnce() {
        SupplyView v = fresh("ZQ15 Ultra");
        assertThat(card(v).state()).isEqualTo(State.WAITING);
        desk.stop(Long.parseLong(v.id()), key(), v.version(), new CardsCommand(List.of(card(v).key()), null));
        v = set(now(v), SupplyEdit.QTY, line(v).id(), "4", "3");
        assertThat(card(v).state()).as("a stopped card waits for a person").isNull();
    }

    @Test
    void nothingIsTakenFromAnAnswerAboutOtherGoods() {
        SupplyView v = generate(fresh("ZQ14 Ultra"));
        tick();
        answers(JobStatus.DONE, "Клавиатура ZQ", "Про клавиатуру");
        tick();
        v = now(v);
        assertThat(card(v).otherGoods()).isFalse();
        v = set(v, SupplyEdit.CARD_BRAND, card(v).key(), " z-q ", "ZQ");
        assertThat(card(v).otherGoods()).isFalse();

        v = set(v, SupplyEdit.CARD_BRAND, card(v).key(), "Другой", card(v).values().get(SupplyEdit.CARD_BRAND));
        assertThat(card(v).otherGoods()).isTrue();
        assertThat(card(v).values()).containsEntry(SupplyEdit.CARD_TEXT, "").containsEntry(SupplyEdit.CARD_PHOTOS, "").containsEntry(SupplyEdit.CARD_BRAND, "Другой");
        assertThat(card(v).values().get(SupplyEdit.CARD_TITLE)).doesNotContain("Клавиатура");
        assertThat(card(v).offered()).containsEntry(SupplyEdit.CARD_TEXT, "Про клавиатуру");
    }

    @Test
    void onePartMadeAgainLeavesTheOthersAndShowsWhatWasBefore() {
        SupplyView v = generate(fresh("ZQ8 Ultra"));
        tick();
        answers(JobStatus.DONE, "Первое", "Старый текст");
        tick();

        v = generate(now(v), Part.TEXT);
        tick();
        answers(JobStatus.DONE, "Второе", "Новый текст");
        tick();

        SupplyNewCard c = card(now(v));
        assertThat(c.values()).containsEntry(SupplyEdit.CARD_TITLE, "Первое").containsEntry(SupplyEdit.CARD_TEXT, "Новый текст");
        assertThat(c.previous()).containsEntry(SupplyEdit.CARD_TEXT, "Старый текст");
    }

    @Test
    void anAnswerNobodyWaitsForChangesNothing() {
        SupplyView v = generate(fresh("ZQ9 Ultra"));
        tick();
        v = now(v);
        answers(JobStatus.DONE, "Поздно", "Поздно");
        desk.stop(Long.parseLong(v.id()), key(), v.version(), new CardsCommand(List.of(card(v).key()), null));
        verify(jobs).cancel(JOB.get());
        tick();

        assertThat(card(now(v)).state()).isNull();
        assertThat(card(now(v)).values().get(SupplyEdit.CARD_TEXT)).isEmpty();
    }

    @Test
    void aFailureIsShownOnTheCardAndCanBeRepeated() {
        SupplyView v = generate(fresh("ZQ10 Ultra"));
        tick();
        answers(JobStatus.FAILED, "", "");
        tick();
        v = now(v);
        assertThat(card(v).state()).isEqualTo(State.FAILED);
        assertThat(card(v).error()).isNotBlank();
        assertThat(card(generate(v)).state()).isEqualTo(State.WAITING);
    }

    @Test
    void whatIsTypedIntoACardIsChecked() {
        SupplyView v = fresh("ZQ11 Ultra");
        String k = card(v).key();
        refused(SupplyError.VALIDATION, () -> set(v, SupplyEdit.CARD_CATEGORY, k, UUID.randomUUID().toString(), ""));
        refused(SupplyError.VALIDATION, () -> set(v, SupplyEdit.CARD_SPECS, k, "{oops", ""));
        refused(SupplyError.VALIDATION, () -> set(v, SupplyEdit.CARD_PHOTOS, k, "javascript:alert(1)", ""));
        refused(SupplyError.NOT_FOUND, () -> set(v, SupplyEdit.CARD_TITLE, "nobody", "x", ""));
        refused(SupplyError.VALIDATION, () -> set(v, SupplyEdit.CARD, line(v).id(), "nobody", ""));
        SupplyView priced = set(v, SupplyEdit.CARD_PRICE, k, "1490", "");
        assertThat(card(priced).missing()).doesNotContain(SupplyEdit.CARD_PRICE);
    }

    @Test
    void theSuggestedPriceIsSeenOnlyWithTheFinanceRight() {
        SupplyView v = fresh("ZQ12 Ultra");
        assertThat(card(v).suggestedMinor()).isNull();
        as(FINANCE);
        v = set(now(v), SupplyEdit.CURRENCY, v.orders().getFirst().id(), "UAH", now(v).orders().getFirst().fields().get(SupplyEdit.CURRENCY));
        v = set(v, SupplyEdit.UNIT, line(v).id(), "496.62", "");
        assertThat(card(v).suggestedMinor()).isEqualTo(99_000);
        as(OWNER);
        assertThat(card(now(v)).suggestedMinor()).isNull();
        assertThat(now(v).toString()).doesNotContain("496.62").doesNotContain("49662").doesNotContain("99000");
    }

    @Test
    void theSearchFindsHiddenCardsAndTellsTheDifference() {
        String model = "KW" + (System.nanoTime() % 100_000);
        UUID white = made(model + " белая");
        SupplyView v = queries.one(Long.parseLong(supplies.byHand(key(), new NewLine(null, model, "黑色", "1", null, null)).id()));

        assertThat(candidates.search(Long.parseLong(v.id()), Long.parseLong(line(v).id()), model.toLowerCase())).singleElement().satisfies(c -> {
            assertThat(c.card().productId()).isEqualTo(white.toString());
            assertThat(c.card().active()).isFalse();
            assertThat(c.differences()).isNotEmpty();
        });
        assertThat(candidates.search(Long.parseLong(v.id()), Long.parseLong(line(v).id()), "нет такого")).isEmpty();
        assertThat(candidates.named(model)).singleElement().satisfies(c -> assertThat(c.card().productId()).isEqualTo(white.toString()));
        assertThat(candidates.named(" ")).isEmpty();
    }

    @Test
    void whatWasChosenForTheSameWordsBeforeComesFirstAndIsOnlyAHint() {
        String cut = "Клавіатура cut" + (System.nanoTime() % 100_000) + " ...";
        UUID white = made("QX61 " + System.nanoTime() % 100_000 + " белая");
        jdbc.update("INSERT INTO suppliers (name) VALUES (?)", cut);
        jdbc.update("INSERT INTO supplier_aliases (supplier_id, source_key, product_id) SELECT id, ?, UUID_TO_BIN(?) FROM suppliers WHERE name = ?",
                cut.toLowerCase() + " | білий", white.toString(), cut);
        SupplyView v = queries.one(Long.parseLong(supplies.byHand(key(), new NewLine(null, cut, "[Білий]", "1", null, null)).id()));

        assertThat(line(v).card()).as("nothing is chosen for the person").isNull();
        assertThat(candidates.search(Long.parseLong(v.id()), Long.parseLong(line(v).id()), "").getFirst()).satisfies(c -> {
            assertThat(c.before()).isTrue();
            assertThat(c.card().productId()).isEqualTo(white.toString());
        });
    }

    private UUID made(String title) {
        try (DbLocks.Held held = cardLock.take()) {
            return cards.create(new NewCard(title, null, null, null, 0));
        }
    }

    @Test
    void twoPeopleMakingTheSameCardGetOne() throws Exception {
        String title = "Новая " + UUID.randomUUID();
        List<UUID> all = atOnce(5, () -> {
            try (DbLocks.Held held = cardLock.take()) {
                return catalog.all().stream().filter(c -> c.title().equals(title)).map(ProcurementCatalog.ShopCard::id).findFirst()
                        .orElseGet(() -> cards.create(new NewCard(title, null, null, null, 0)));
            }
        });

        assertThat(all).hasSize(5).containsOnly(all.getFirst());
        assertThat(jdbc.queryForMap("SELECT active, stock FROM products WHERE title = ?", title)).satisfies(p -> {
            assertThat(p.get("active")).isEqualTo(false);
            assertThat(p.get("stock")).isEqualTo(0);
        });
        refused(CatalogError.PRODUCT_TITLE_TAKEN, () -> cards.create(new NewCard(title, null, null, null, 0)));
    }

    @Test
    void theFirstVariantIsNotAddedOverUnitsNobodyAssigned() {
        Product p = product(100_000, 2);
        UUID id = UUID.fromString(id(p));
        refused(CatalogError.FIRST_VARIANT_HAS_STOCK, () -> cards.variant(id, "Тубус"));
        SupplyView v = queries.one(Long.parseLong(supplies.byHand(key(), new NewLine(null, "ZQ13", "x", "1", null, null)).id()));
        refused(CatalogError.FIRST_VARIANT_HAS_STOCK, () -> set(v, SupplyEdit.PRODUCT, line(v).id(), id + "/NEW", ""));

        UUID empty = made("Пустая " + UUID.randomUUID());
        UUID tube = cards.variant(empty, "Тубус");
        assertThat(cards.variant(empty, " тубус ")).isEqualTo(tube);
    }

    @Test
    void aSupplierHasOneNameAndAnOldPageDoesNotOverwrite() throws Exception {
        String name = "Seller " + UUID.randomUUID();
        UUID k = key();
        SupplierCard made = sellers.create(k, name, null);
        assertThat(sellers.create(k, name, null)).isEqualTo(made);
        refused(SupplyError.DUPLICATE_SUPPLIER, () -> sellers.create(key(), " " + name.toUpperCase(), null));

        SupplierCard noted = sellers.change(Long.parseLong(made.id()), key(), new SupplierEdit(null, "Долго шлёт", null, made.stamp()));
        refused(SupplyError.SUPPLIER_CHANGED, () -> sellers.change(Long.parseLong(made.id()), key(), new SupplierEdit("X", null, null, made.stamp())));
        sellers.change(Long.parseLong(made.id()), key(), new SupplierEdit(null, null, true, noted.stamp()));
        assertThat(sellers.list(name, false)).isEmpty();
        assertThat(sellers.list(name, true)).singleElement().satisfies(s -> assertThat(s.note()).isEqualTo("Долго шлёт"));
    }

    @Test
    void whatTheWordsMeantIsTakenBackOnceAndEveryPlaceIsNamed() {
        String supplier = sellers.create(key(), "Memory " + UUID.randomUUID(), null).id();
        SupplyView v = remembered(supplier);
        SupplyView other = remembered(supplier);
        long id = Long.parseLong(v.id());
        long lineId = Long.parseLong(line(v).id());
        refused(SupplyError.ALREADY_REVOKED, () -> memory.revoke(id, key(), v.version(), lineId, "не тот"));

        SupplyLine l = lines.findById(lineId).orElseThrow();
        memory.observed(l, new byte[]{1}, 9_000_000_001L, true);
        memory.observed(l, new byte[]{1}, 9_000_000_001L, true);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM supply_events WHERE memory_key = ?", Integer.class, l.getMemoryKey())).isEqualTo(1);

        refused(SupplyError.REASON_REQUIRED, () -> memory.revoke(id, key(), v.version(), lineId, " "));
        assertThat(memory.revoke(id, key(), v.version(), lineId, "не тот").supplies()).extracting(SupplyMemory.LinkedSupply::id).contains(other.id());
        refused(SupplyError.ALREADY_REVOKED, () -> memory.revoke(id, key(), now(v).version(), lineId, "не тот"));
    }

    private SupplyView remembered(String supplier) {
        SupplyView v = queries.one(Long.parseLong(supplies.byHand(key(), new NewLine(null, "MEM Mouse", "Black", "1", null, null)).id()));
        v = set(v, SupplyEdit.SUPPLIER, v.orders().getFirst().id(), supplier, "");
        return set(v, SupplyEdit.PRODUCT, line(v).id(), id(product(100_000)), "");
    }

    private static <T> List<T> atOnce(int n, Callable<T> what) throws Exception {
        try (var pool = Executors.newFixedThreadPool(n)) {
            List<Future<T>> all = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                all.add(pool.submit(what));
            }
            List<T> out = new ArrayList<>();
            for (Future<T> f : all) {
                out.add(f.get());
            }
            return out;
        }
    }
}
