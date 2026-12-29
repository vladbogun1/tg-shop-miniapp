package com.maxsolch.shop.preorder.app;

import org.springframework.test.util.ReflectionTestUtils;
import com.maxsolch.shop.procurement.app.ProcurementSettings;
import com.maxsolch.shop.preorder.domain.PreorderEvents;
import com.maxsolch.shop.preorder.domain.PreorderSubscription;
import com.maxsolch.shop.preorder.infra.PreorderSubscriptionRepository;
import com.maxsolch.shop.procurement.app.BatchCatalog;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.procurement.domain.PreorderBatch.Distribution;
import com.maxsolch.shop.preorder.app.PreorderDtos.SubscribeRequest;
import com.maxsolch.shop.preorder.domain.PreorderSubscription.Status;
import com.maxsolch.shop.catalog.infra.ProductRepository;
import com.maxsolch.shop.settings.app.SettingsService;
import com.maxsolch.shop.platform.error.DomainException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import com.maxsolch.shop.platform.tx.DomainEvents;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PreorderQueueServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-27T10:00:00Z");
    private static final long USER = 42L;

    @Mock
    PreorderSubscriptionRepository subs;
    @Mock
    BatchCatalog batches;
    @Mock
    ProductRepository products;
    @Mock
    SettingsService settings;
    @Mock
    DomainEvents events;
    @Mock
    PreorderNotices notices;
    @Mock
    Messages messages;
    @Mock
    com.maxsolch.shop.translation.app.TranslationService translations;

    PreorderQueueService service;
    PreorderHoldExpiry expiry;
    Product product;
    final AtomicLong ids = new AtomicLong(100);

    private static PreorderSubscription place(long id) {
        return org.mockito.ArgumentMatchers.argThat(s -> s != null && s.getId() == id);
    }

    @BeforeEach
    void setUp() {
        com.maxsolch.shop.catalog.app.Products productsApp = new com.maxsolch.shop.catalog.app.Products(products, org.mockito.Mockito.mock(com.maxsolch.shop.catalog.infra.ProductImageRepository.class));
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        PreorderCards cards = new PreorderCards(subs, batches, productsApp, translations, clock,
                new com.maxsolch.shop.platform.time.ShopZone("Europe/Kyiv"));
        service = new PreorderQueueService(subs, batches, productsApp, settings, events, notices, messages, cards, clock);
        expiry = new PreorderHoldExpiry(subs, productsApp, notices, service, clock,
                new org.springframework.transaction.support.AbstractPlatformTransactionManager() {
                    @Override
                    protected Object doGetTransaction() {
                        return new Object();
                    }

                    @Override
                    protected void doBegin(Object t, org.springframework.transaction.TransactionDefinition d) {
                    }

                    @Override
                    protected void doCommit(org.springframework.transaction.support.DefaultTransactionStatus st) {
                    }

                    @Override
                    protected void doRollback(org.springframework.transaction.support.DefaultTransactionStatus st) {
                    }
                });
        product = new Product();
        ReflectionTestUtils.setField(product, "id", UuidUtil.toBytes(UUID.randomUUID()));
        product.retitle("Lamzu Maya");
        product.changeStock(0);
        when(products.findByIdForUpdate(any())).thenReturn(Optional.of(product));
        when(products.findById(any())).thenReturn(Optional.of(product));
        when(settings.getBool(ProcurementSettings.PREORDER_ANY_PRODUCT)).thenReturn(true);
        when(settings.getInt(PreorderSettings.PREORDER_MAX_ACTIVE)).thenReturn(20);
        when(settings.getInt(ProcurementSettings.PREORDER_HOLD_HOURS)).thenReturn(24);
        when(settings.getInt(PreorderSettings.ANTIBOT_MAX_QTY_PER_PRODUCT)).thenReturn(0);
        when(subs.save(any())).thenAnswer(inv -> {
            PreorderSubscription s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(ids.incrementAndGet());
            }
            return s;
        });
        when(batches.publicLines(any())).thenReturn(List.of());
        when(batches.publicLines()).thenReturn(List.of());
    }

    private SubscribeRequest req(int qty) {
        return new SubscribeRequest(UuidUtil.toString(product.getId()), null, qty);
    }

    private PreorderSubscription seat(long id, long user, Status status, int qty, int held, int minutesAgo) {
        PreorderSubscription s = new PreorderSubscription();
        s.setId(id);
        s.setUserId(user);
        s.setProductId(product.getId());
        s.setQty(qty);
        s.moveTo(status);
        s.setHeldQty(held);
        s.setCreatedAt(NOW.minus(Duration.ofMinutes(minutesAgo)));
        return s;
    }

    // ---- subscribe

    @Test
    void subscribeJoinsTheQueueWhenOutOfStock() {
        var dto = service.subscribe(USER, PreorderQueueService.SOURCE_WEB, req(2));

        ArgumentCaptor<PreorderSubscription> saved = ArgumentCaptor.forClass(PreorderSubscription.class);
        verify(subs).save(saved.capture());
        assertThat(saved.getValue().getUserId()).isEqualTo(USER);
        assertThat(saved.getValue().getQty()).isEqualTo(2);
        assertThat(saved.getValue().getStatus().name()).isEqualTo("WAITING");
        assertThat(saved.getValue().getSource()).isEqualTo("WEB");
        assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
        assertThat(dto.status()).isEqualTo("WAITING");
        verify(notices).subscribed(any());
    }

    @Test
    void subscribeIsRefusedWhileSomethingIsFree() {
        product.changeStock(1);

        assertThatThrownBy(() -> service.subscribe(USER, "MINIAPP", req(1)))
                .isInstanceOf(DomainException.BadRequest.class);
        verify(subs, never()).save(any());
    }

    @Test
    void subscribeIsAllowedWhenTheOnlyUnitIsHeldForSomebodyElse() {
        product.changeStock(1);
        when(subs.queue(any(), isNull())).thenReturn(List.of(seat(1, 7, Status.HELD, 1, 1, 60)));

        service.subscribe(USER, "MINIAPP", req(1));

        verify(subs).save(any());
    }

    @Test
    void subscribeWithoutABatchNeedsTheAnyProductSetting() {
        when(settings.getBool(ProcurementSettings.PREORDER_ANY_PRODUCT)).thenReturn(false);

        assertThatThrownBy(() -> service.subscribe(USER, "MINIAPP", req(1)))
                .isInstanceOf(DomainException.BadRequest.class);
    }

    @Test
    void subscribeAgainChangesTheQuantityInsteadOfADuplicate() {
        PreorderSubscription mine = seat(5, USER, Status.WAITING, 1, 0, 30);
        when(subs.findLive(eq(USER), any(), isNull())).thenReturn(List.of(mine));

        var dto = service.subscribe(USER, "MINIAPP", req(3));

        assertThat(mine.getQty()).isEqualTo(3);
        assertThat(dto.id()).isEqualTo(5);
        verify(notices, never()).subscribed(any());
    }

    @Test
    void subscribeChecksQuantityAndTheLimitOfQueues() {
        assertThatThrownBy(() -> service.subscribe(USER, "MINIAPP", req(11)))
                .isInstanceOf(DomainException.BadRequest.class);

        when(subs.countByUserIdAndStatusIn(eq(USER), any())).thenReturn(20L);
        assertThatThrownBy(() -> service.subscribe(USER, "MINIAPP", req(1)))
                .isInstanceOf(DomainException.BadRequest.class);
    }

    @Test
    void subscribeToAHiddenProductIsRefused() {
        product.showInShop(false);

        assertThatThrownBy(() -> service.subscribe(USER, "MINIAPP", req(1)))
                .isInstanceOf(DomainException.BadRequest.class);
    }

    // ---- hand-out

    @Test
    void handOutHoldsUnitsForTheFirstPeopleAndTellsTheRest() {
        product.changeStock(2);
        List<PreorderSubscription> queue = new ArrayList<>(List.of(
                seat(1, 11, Status.WAITING, 1, 0, 300),
                seat(2, 12, Status.WAITING, 1, 0, 200),
                seat(3, 13, Status.WAITING, 1, 0, 100)));
        when(subs.lockQueue(any(), isNull())).thenReturn(queue);

        var out = service.handOut(product, null, 9L, Distribution.QUEUE_HOLD, 24, true);

        assertThat(out.heldPeople()).isEqualTo(2);
        assertThat(out.shortPeople()).isEqualTo(1);
        assertThat(queue.get(0).getStatus().name()).isEqualTo("HELD");
        assertThat(queue.get(0).getHeldQty()).isEqualTo(1);
        assertThat(queue.get(0).getHoldUntil()).isEqualTo(NOW.plus(Duration.ofHours(24)));
        assertThat(queue.get(0).getBatchId()).isEqualTo(9L);
        assertThat(queue.get(2).getStatus().name()).isEqualTo("WAITING");
        verify(notices).stillWaiting(place(3), eq(1));
    }

    @Test
    void handOutAllAtOnceNotifiesEverybodyWithoutHolding() {
        product.changeStock(1);
        List<PreorderSubscription> queue = new ArrayList<>(List.of(
                seat(1, 11, Status.WAITING, 1, 0, 300),
                seat(2, 12, Status.WAITING, 1, 0, 200)));
        when(subs.lockQueue(any(), isNull())).thenReturn(queue);

        var out = service.handOut(product, null, 9L, Distribution.ALL_AT_ONCE, 24, true);

        assertThat(out.notifiedPeople()).isEqualTo(2);
        assertThat(queue).allMatch(s -> s.getStatus().name().equals("NOTIFIED") && s.getHeldQty() == 0
                && s.getHoldUntil() != null);
    }

    @Test
    void handOutDoesNothingWhenEverythingIsAlreadyHeld() {
        product.changeStock(1);
        List<PreorderSubscription> queue = new ArrayList<>(List.of(
                seat(1, 11, Status.HELD, 1, 1, 300),
                seat(2, 12, Status.WAITING, 1, 0, 200)));
        when(subs.lockQueue(any(), isNull())).thenReturn(queue);

        var out = service.handOut(product, null, null, Distribution.QUEUE_HOLD, 24, true);

        assertThat(out.heldPeople()).isZero();
        assertThat(queue.get(1).getStatus().name()).isEqualTo("WAITING");
    }

    // ---- leaving, buying, expiry

    @Test
    void leavingWithAHoldPassesTheUnitToTheNextPerson() {
        product.changeStock(1);
        PreorderSubscription mine = seat(1, USER, Status.HELD, 1, 1, 300);
        mine.setHoldUntil(NOW.plus(Duration.ofHours(5)));
        PreorderSubscription next = seat(2, 12, Status.WAITING, 1, 0, 200);
        when(subs.findById(1L)).thenReturn(Optional.of(mine));
        when(subs.lockQueue(any(), isNull())).thenReturn(new ArrayList<>(List.of(next)));

        service.unsubscribe(USER, 1);

        assertThat(mine.getStatus().name()).isEqualTo("CANCELLED");
        assertThat(mine.getHeldQty()).isZero();
        assertThat(next.getStatus().name()).isEqualTo("HELD");
    }

    @Test
    void someoneElsesPlaceCannotBeLeft() {
        when(subs.findById(1L)).thenReturn(Optional.of(seat(1, 99, Status.WAITING, 1, 0, 10)));

        assertThatThrownBy(() -> service.unsubscribe(USER, 1)).isInstanceOf(DomainException.NotFound.class);
    }

    @Test
    void buyingClosesThePlaceAndAnUnusedHoldGoesOn() {
        product.changeStock(1);
        PreorderSubscription mine = seat(1, USER, Status.HELD, 2, 2, 300);
        PreorderSubscription next = seat(2, 12, Status.WAITING, 1, 0, 200);
        when(subs.lockLive(eq(USER), any(), isNull())).thenReturn(List.of(mine));
        when(subs.lockQueue(any(), isNull())).thenReturn(new ArrayList<>(List.of(next)));
        byte[] orderId = UuidUtil.toBytes(UUID.randomUUID());

        service.onOrderPlaced(USER, orderId, List.<byte[][]>of(new byte[][]{product.getId(), null}));

        assertThat(mine.getStatus().name()).isEqualTo("BOUGHT");
        assertThat(mine.getOrderId()).isEqualTo(orderId);
        assertThat(next.getStatus().name()).isEqualTo("HELD");
    }

    @Test
    void anExpiredHoldGoesToTheNextPerson() {
        product.changeStock(1);
        PreorderSubscription late = seat(1, 11, Status.HELD, 1, 1, 3000);
        late.setHoldUntil(NOW.minus(Duration.ofMinutes(1)));
        PreorderSubscription next = seat(2, 12, Status.WAITING, 1, 0, 200);
        when(subs.findExpiredHoldIds(eq(NOW), any())).thenReturn(List.<Object[]>of(new Object[]{1L, product.getId()}));
        when(subs.findForUpdate(1L)).thenReturn(Optional.of(late));
        when(subs.lockQueue(any(), isNull())).thenReturn(new ArrayList<>(List.of(next)));

        assertThat(expiry.expireHolds()).isEqualTo(1);

        assertThat(late.getStatus().name()).isEqualTo("EXPIRED");
        assertThat(next.getStatus().name()).isEqualTo("HELD");
        verify(notices).holdExpired(place(1));
        verify(notices).holdGranted(place(2));
    }

    @Test
    void oneBadHoldDoesNotStopTheOthers() {
        product.changeStock(1);
        PreorderSubscription late = seat(2, 12, Status.HELD, 1, 1, 3000);
        late.setHoldUntil(NOW.minus(Duration.ofMinutes(1)));
        when(subs.findExpiredHoldIds(eq(NOW), any())).thenReturn(List.<Object[]>of(
                new Object[]{1L, product.getId()}, new Object[]{2L, product.getId()}));
        when(subs.findForUpdate(1L)).thenThrow(new IllegalStateException("broken row"));
        when(subs.findForUpdate(2L)).thenReturn(Optional.of(late));
        when(subs.lockQueue(any(), isNull())).thenReturn(new ArrayList<>());

        assertThat(expiry.expireHolds()).isEqualTo(1);

        assertThat(late.getStatus().name()).isEqualTo("EXPIRED");
    }

    @Test
    void aHoldBoughtJustBeforeTheJobIsNotExpired() {
        product.changeStock(1);
        PreorderSubscription bought = seat(1, 11, Status.BOUGHT, 1, 0, 3000);
        bought.setHoldUntil(NOW.minus(Duration.ofMinutes(1)));
        when(subs.findExpiredHoldIds(eq(NOW), any())).thenReturn(List.<Object[]>of(new Object[]{1L, product.getId()}));
        when(subs.findForUpdate(1L)).thenReturn(Optional.of(bought)); // the fresh row: the buyer won the race

        assertThat(expiry.expireHolds()).isZero();

        assertThat(bought.getStatus().name()).isEqualTo("BOUGHT");
        verify(notices, never()).holdExpired(any());
    }

    @Test
    void aHoldIsRemindedOnce() {
        PreorderSubscription s = seat(1, 11, Status.HELD, 1, 1, 3000);
        when(subs.findHoldsToRemind(eq(NOW), eq(NOW.plus(Duration.ofHours(3))), any())).thenReturn(List.of(s));

        assertThat(expiry.remindHolds()).isEqualTo(1);
        assertThat(s.getRemindedAt()).isEqualTo(NOW);
        verify(notices).holdEnding(place(1));
    }

    @Test
    void heldForOthersReadsTheRepository() {
        when(subs.lockQueue(any(), isNull())).thenReturn(List.of(
                seat(1, USER, Status.HELD, 1, 1, 60),
                seat(2, 12, Status.HELD, 2, 2, 50),
                seat(3, 13, Status.HELD, 1, 1, 40),
                seat(4, 14, Status.WAITING, 1, 0, 30)));

        assertThat(new QueueStockHolds(service, subs).heldForOthers(product.getId(), null, USER)).isEqualTo(3);

    }

    // ---- stock coming back / leaving outside checkout

    @Test
    void unitsReturnedToTheShelfGoToTheQueue() {
        product.changeStock(1);
        PreorderSubscription next = seat(2, 12, Status.WAITING, 1, 0, 200);
        when(subs.lockQueue(any(), isNull())).thenReturn(new ArrayList<>(List.of(next)));

        service.onStockReturned(product, null);

        assertThat(next.getStatus().name()).isEqualTo("HELD");
        assertThat(next.getHoldUntil()).isEqualTo(NOW.plus(Duration.ofHours(24)));
        verify(notices).holdGranted(place(2));
    }

    @Test
    void unitsTakenFromTheShelfSendTheLatestHoldsBackToWaiting() {
        PreorderSubscription first = seat(1, 11, Status.HELD, 1, 1, 300);
        PreorderSubscription second = seat(2, 12, Status.HELD, 2, 2, 200);
        second.setHoldUntil(NOW.plus(Duration.ofHours(10)));
        when(subs.lockQueue(any(), isNull())).thenReturn(new ArrayList<>(List.of(first, second)));

        service.onStockTaken(product, null, 1);

        assertThat(first.getStatus().name()).isEqualTo("HELD");
        assertThat(second.getStatus().name()).isEqualTo("WAITING");
        assertThat(second.getHeldQty()).isZero();
        assertThat(second.getHoldUntil()).isNull();
    }

    @Test
    void takingFewerUnitsShrinksTheLatestHold() {
        PreorderSubscription only = seat(1, 11, Status.HELD, 3, 3, 300);
        when(subs.lockQueue(any(), isNull())).thenReturn(new ArrayList<>(List.of(only)));

        service.onStockTaken(product, null, 2);

        assertThat(only.getStatus().name()).isEqualTo("HELD");
        assertThat(only.getHeldQty()).isEqualTo(2);
    }
}
