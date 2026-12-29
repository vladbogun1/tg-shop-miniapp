package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.app.AiDocumentReads;
import com.maxsolch.shop.ai.app.AiDocumentReads.Outcome;
import com.maxsolch.shop.ai.app.AiDocumentReads.State;
import com.maxsolch.shop.ai.app.AiPictures;
import com.maxsolch.shop.ai.domain.AiFile;
import com.maxsolch.shop.ai.infra.AiFileRepository;
import com.maxsolch.shop.it.AbstractMysqlIT;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.security.AdminAccess;
import com.maxsolch.shop.platform.security.AuthPrincipal;
import com.maxsolch.shop.platform.security.Role;
import com.maxsolch.shop.procurement.app.SupplyEdits.EditCommand;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyOrder;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyPosition;
import com.maxsolch.shop.procurement.app.SupplyViews.SupplyView;
import com.maxsolch.shop.procurement.domain.NbuRates;
import com.maxsolch.shop.procurement.domain.Supply;
import com.maxsolch.shop.procurement.domain.SupplyEdit;
import com.maxsolch.shop.procurement.domain.SupplyError;
import com.maxsolch.shop.procurement.domain.SupplyLine;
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
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/** Orders read from pictures go from one supply to another with the pictures, with what was said about them and with their own charges. */
class SupplyDraftRegroupIT extends AbstractMysqlIT {

    private static final long FINANCE = 8_500_001L;

    @Autowired
    Supplies supplies;
    @Autowired
    SupplyEdits edits;
    @Autowired
    SupplyDocuments documents;
    @Autowired
    SupplyQueries queries;
    @Autowired
    SupplyReading reading;
    @Autowired
    SupplyReadingEnd ended;
    @Autowired
    SupplyTransferring transferring;
    @Autowired
    SupplyMerging merging;
    @Autowired
    SupplyFixing fixing;
    @Autowired
    SupplyCosts costs;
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

    private final Map<Long, Long> fileOfLook = new HashMap<>();
    private long looks;
    private boolean numbered = true;
    private boolean delivered;

    @BeforeEach
    void setUp() {
        when(rights.canSeeFinance(anyLong())).thenReturn(true);
        when(bank.rate(any(), any())).thenReturn(new BigDecimal("6.10"));
        when(pictures.sizes(any())).thenAnswer(c -> {
            Map<Long, AiPictures.Pixels> out = new HashMap<>();
            c.<Collection<Long>>getArgument(0).forEach(id -> out.put(id, new AiPictures.Pixels(1170, 2532)));
            return out;
        });
        when(ai.start(anyLong(), any())).thenAnswer(c -> {
            fileOfLook.put(++looks, c.<AiDocumentReads.Look>getArgument(1).parts().getFirst().fileId());
            return looks;
        });
        when(ai.outcome(anyLong(), anyLong())).thenAnswer(c -> answer(fileOfLook.get(c.<Long>getArgument(0))));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new AuthPrincipal(FINANCE, Role.ADMIN), null, List.of()));
    }

    @AfterEach
    void nobody() {
        SecurityContextHolder.clearContext();
    }

    private Outcome answer(long file) {
        String more = !delivered ? "" : """
                , {"kind": "FREIGHT", "raw": "运费", "amount": "10.00", "bbox": [0, 210, 1000, 240]},
                  {"kind": "TOTAL", "raw": "合计", "amount": "256.90", "bbox": [0, 250, 1000, 290]}""";
        String no = !numbered ? "" : """
                {"kind": "ORDER_NO", "raw": "77%08d", "bbox": [0, 10, 1000, 60]},""".formatted(file);
        return new Outcome(State.DONE, """
                {"pages": [{"pageId": "p%d", "visibleItemCount": 1, "blocks": [%s{"kind": "ITEM", "raw": "x", "bbox": [0, 100, 1000, 200],
                  "title": "ATTACK SHARK X%d", "variant": "white", "qty": "2", "unitPrice": "123.45", "currency": "CNY"}%s], "unresolved": []}]}
                """.formatted(file, no, file, more), null, null);
    }

    private static UUID key() {
        return UUID.randomUUID();
    }

    private static void refused(SupplyError with, ThrowingCallable what) {
        assertThat(catchThrowable(what)).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.errorCode()).isEqualTo(with));
    }

    private long picture() {
        String name = UUID.randomUUID().toString();
        return files.save(AiFile.of(FINANCE, name, "a.png", "it/" + name, "image/png", 3, null, name.replace("-", "").repeat(2), Instant.now())).getId();
    }

    private SupplyView see(long id) {
        return queries.one(id);
    }

    private long version(long id) {
        return see(id).version();
    }

    /** A supply of an upload for each picture, read to the end. */
    private long read(long... pictures) {
        long id = Long.parseLong(supplies.fromPictures(key(), List.of(pictures[0])).id());
        for (int i = 1; i < pictures.length; i++) {
            documents.add(id, key(), version(id), List.of(pictures[i]));
        }
        for (SupplyOrder o : see(id).orders()) {
            long document = Long.parseLong(o.id());
            for (int i = 0; i < 10 && !reading.advance(document); i++) {
                assertThat(i).isLessThan(9);
            }
            ended.take(document);
        }
        for (int i = 0; i < 200; i++) {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM supply_events WHERE supply_id = ? AND event_type = 'RATE'", Integer.class, id) > 0) {
                return id;
            }
            java.util.concurrent.locks.LockSupport.parkNanos(50_000_000);
        }
        throw new AssertionError("no rate");
    }

    private List<SupplyPosition> lines(long id) {
        return see(id).orders().stream().flatMap(o -> o.positions().stream()).filter(p -> p.state() == SupplyLine.State.ACTIVE).toList();
    }

    private void set(long id, SupplyEdit field, String target, String value, String expected) {
        edits.edit(id, key(), version(id), new EditCommand(field, target, value, expected));
    }

    @Test
    void anOrderGoesWithItsPictureAndWithWhatWasSaidAboutItAndComesBack() {
        long a = picture();
        long b = picture();
        long v = read(a, b);
        assertThat(see(v).orders()).hasSize(2);
        SupplyPosition second = lines(v).getLast();
        set(v, SupplyEdit.QTY, second.id(), "5", "2");
        long cost = see(v).sums().costUahMinor();

        long w = Long.parseLong(transferring.transfer(v, key(), version(v), null, null, List.of(Long.valueOf(second.id()))).others().getFirst().id());
        assertThat(lines(v)).hasSize(1);
        assertThat(lines(w)).singleElement().satisfies(p -> assertThat(p.qty()).isEqualTo(5));
        assertThat(see(w).orders()).singleElement().satisfies(o -> assertThat(o.pictures()).singleElement()
                .satisfies(p -> assertThat(p.fileId()).isEqualTo(String.valueOf(b))));
        assertThat(see(w).rates()).containsEntry("CNY", "6.1");
        assertThat(see(v).sums().costUahMinor() + see(w).sums().costUahMinor()).isEqualTo(cost);
        refused(SupplyError.NOTHING_LEFT, () -> transferring.transfer(w, key(), version(w), v, version(v), List.of(Long.valueOf(lines(w).getFirst().id()))));

        merging.merge(v, key(), version(v), Map.of(w, version(w)));
        assertThat(see(w).phase()).isEqualTo(Supply.Phase.MERGED);
        assertThat(lines(v)).extracting(SupplyPosition::qty).containsExactly(2, 5);
        assertThat(see(v).sums().costUahMinor()).isEqualTo(cost);
        refused(SupplyError.FILE_USED, () -> supplies.fromPictures(key(), List.of(b)));

        set(v, SupplyEdit.QTY, lines(v).getLast().id(), "6", "5");
        merging.undo(v, key(), version(v), w, version(w));
        assertThat(see(w).phase()).isEqualTo(Supply.Phase.REVIEW);
        assertThat(lines(v)).extracting(SupplyPosition::qty).containsExactly(2);
        assertThat(lines(w)).extracting(SupplyPosition::qty).containsExactly(6);
        assertThat(see(w).rates()).containsEntry("CNY", "6.1");
    }

    private long fixed(long picture) {
        long v = read(picture);
        set(v, SupplyEdit.NAME, lines(v).getFirst().id(), "LOOKED", "");
        set(v, SupplyEdit.PRODUCT, lines(v).getFirst().id(), id(product(190_000)), "");
        set(v, SupplyEdit.PRODUCT_REASON, lines(v).getFirst().id(), "тот же товар", "");
        set(v, SupplyEdit.FREIGHT, "supply", "FREE", "");
        assertThat(see(v).blockers()).as("%s", see(v).questions()).isEmpty();
        fixing.fix(v, key(), version(v));
        return v;
    }

    private List<String> charges(long id) {
        return costs.view(id).expenses().stream().map(e -> e.kind() + " " + e.amountMinor() + " " + e.currency() + " " + e.uahMinor() + " " + e.charge()).toList();
    }

    @Test
    void whatTheSupplierTookOnTheOrderIsBookedWithItOnceAndGoesWithIt() {
        delivered = true;
        String charge = "FREIGHT 1000 CNY 6100 true";
        long v = fixed(picture());
        assertThat(charges(v)).containsExactly(charge);
        assertThat(costs.view(v).rows()).singleElement().satisfies(r -> {
            assertThat(r.purchaseMinor()).isEqualTo(150_609);
            assertThat(r.extraAfterMinor()).isEqualTo(6_100);
        });
        String expense = costs.view(v).expenses().getFirst().id();
        refused(SupplyError.FIELD_LOCKED, () -> costs.preview(v, new SupplyCostViews.SupplyCostCommand(SupplyCostViews.SupplyCostAction.REMOVE, expense, null, false, false, null)));
        assertThat(costs.view(v).gaps()).containsExactly(com.maxsolch.shop.procurement.domain.SupplyCostGap.GOODS_COMING);

        fixing.reopen(v, key(), version(v), "проверить ещё раз");
        fixing.fix(v, key(), version(v));
        assertThat(charges(v)).containsExactly(charge);

        long w = fixed(picture());
        merging.merge(v, key(), version(v), Map.of(w, version(w)));
        assertThat(charges(v)).containsExactly(charge, charge);
        assertThat(costs.view(v).rows()).extracting(SupplyCostViews.SupplyCostRow::extraAfterMinor).containsExactly(6_100L, 6_100L);
        merging.undo(v, key(), version(v), w, version(w));
        assertThat(charges(v)).containsExactly(charge);
        assertThat(charges(w)).containsExactly(charge);
    }

    @Test
    void theSuppliesMustNotContradictEachOther() {
        long v = read(picture());
        long w = read(picture());
        set(w, SupplyEdit.RATE, "CNY", "6.5", "6.1");
        refused(SupplyError.MERGE_CONFLICT, () -> merging.merge(v, key(), version(v), Map.of(w, version(w))));
        assertThat(see(w).phase()).isEqualTo(Supply.Phase.REVIEW);
        assertThat(lines(w)).hasSize(1);
        set(v, SupplyEdit.RATE, "CNY", "6.5", "6.1");
        merging.merge(v, key(), version(v), Map.of(w, version(w)));
        assertThat(lines(v)).hasSize(2);
    }

    @Test
    void ordersThatCannotBeToldApartStayInTheirSupplies() {
        numbered = false;
        long v = read(picture());
        long w = read(picture());
        refused(SupplyError.MERGE_CONFLICT, () -> merging.merge(v, key(), version(v), Map.of(w, version(w))));
        assertThat(lines(v)).hasSize(1);
        assertThat(lines(w)).hasSize(1);
    }

    @Test
    void aSupplyStillBeingReadIsLeftAlone() {
        long v = read(picture());
        long w = Long.parseLong(supplies.fromPictures(key(), List.of(picture())).id());
        refused(SupplyError.READING_RUNNING, () -> merging.merge(v, key(), version(v), Map.of(w, version(w))));
    }
}
