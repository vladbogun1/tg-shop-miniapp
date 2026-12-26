package com.maxsolch.shop.order.app;

import org.springframework.test.util.ReflectionTestUtils;
import com.maxsolch.shop.order.domain.OrderFixtures;
import com.maxsolch.shop.order.domain.OrderStates;
import com.maxsolch.shop.order.domain.GiftCaseRules;
import com.maxsolch.shop.cart.app.CartService;
import com.maxsolch.shop.promo.app.PromoService;
import com.maxsolch.shop.platform.util.UuidUtil;
import com.maxsolch.shop.inventory.app.LotLedger;
import com.maxsolch.shop.inventory.app.Stock;
import com.maxsolch.shop.inventory.domain.StockHolds;
import com.maxsolch.shop.order.domain.Order;
import com.maxsolch.shop.order.domain.OrderItem;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.payment.domain.PaymentOption;
import com.maxsolch.shop.catalog.domain.Product;
import com.maxsolch.shop.catalog.domain.ProductVariant;
import com.maxsolch.shop.platform.i18n.Messages;
import com.maxsolch.shop.preorder.app.PreorderQueueService;
import com.maxsolch.shop.order.infra.OrderRepository;
import com.maxsolch.shop.payment.infra.PaymentOptionRepository;
import com.maxsolch.shop.catalog.infra.ProductRepository;
import com.maxsolch.shop.promo.infra.PromoCodeRepository;
import com.maxsolch.shop.platform.error.DomainException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.maxsolch.shop.platform.tx.DomainEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The stock side of an order through the public {@link OrderService} methods: reserve on checkout and on
 * adding a line, give back on REJECT / removing a line / a smaller quantity, the FIFO lots
 * ({@link LotLedger}) and the pre-order queue ({@link PreorderQueueService}) that go with every move.
 */
@ExtendWith(MockitoExtension.class)
class OrderStockTest {

    @Mock OrderRepository orderRepository;
    @Mock ProductRepository productRepository;
    @Mock PromoCodeRepository promoCodeRepository;
    @Mock PaymentOptionRepository paymentOptionRepository;
    @Mock DomainEvents events;
    @Mock PromoService promoService;
    @Mock CartService cartService;
    @Mock Messages messages;
    @Mock EntityManager entityManager;
    @Mock LotLedger lots;
    @Mock PreorderQueueService queue;
    @Mock StockHolds holds;

    OrderApp app;
    Checkout service;
    PaymentOption pay;

    @BeforeEach
    void setUp() {
        app = newApp();
        service = app.checkout();
        lenient().when(promoService.remainingUses(any(), any())).thenReturn(Long.MAX_VALUE);
        lenient().when(messages.current(any(String.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(messages.current(any(String.class), any(Object[].class))).thenAnswer(inv -> inv.getArgument(0));
        pay = new PaymentOption();
        pay.setId(UuidUtil.randomBytes());
        pay.setTitle("Полная оплата");
        pay.setActive(true);
        lenient().when(paymentOptionRepository.findById(any())).thenReturn(Optional.of(pay));
        lenient().when(orderRepository.save(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            if (o.getId() == null) {
                OrderFixtures.set(o, "id", UuidUtil.randomBytes());
            }
            return o;
        });
    }

    private OrderApp newApp() {
        Stock shelf = new Stock(new com.maxsolch.shop.catalog.app.Products(productRepository, org.mockito.Mockito.mock(com.maxsolch.shop.catalog.infra.ProductImageRepository.class)), messages, lots, holds);
        return OrderApp.create(orderRepository, productRepository, promoCodeRepository,
                paymentOptionRepository, events, promoService, cartService, messages, entityManager,
                new OrderStock(new com.maxsolch.shop.catalog.app.Products(productRepository, org.mockito.Mockito.mock(com.maxsolch.shop.catalog.infra.ProductImageRepository.class)), shelf, queue), shelf, org.mockito.Mockito.mock(MoneyLedger.class));
    }

    private Product product(int stock) {
        Product p = new Product();
        ReflectionTestUtils.setField(p, "id", UuidUtil.randomBytes());
        p.retitle("Мишка");
        p.reprice(1_000);
        p.changeStock(stock);
        p.showInShop(true);
        ReflectionTestUtils.setField(p, "variants", new ArrayList<>());
        lenient().when(productRepository.findByIdForUpdate(p.getId())).thenReturn(Optional.of(p));
        return p;
    }

    private ProductVariant variant(Product p, String name, int stock) {
        ProductVariant v = new ProductVariant();
        v.assignId(UuidUtil.randomBytes());
        v.attachTo(p);
        v.rename(name);
        v.changeStock(stock);
        p.getVariants().add(v);
        p.changeStock(p.getVariants().stream().mapToInt(ProductVariant::getStock).sum());
        return v;
    }

    private Order order(OrderStatus status) {
        Order o = new Order();
        OrderFixtures.set(o, "id", UuidUtil.randomBytes());
        OrderStates.withStatus(o, status);
        OrderFixtures.set(o, "items", new ArrayList<>());
        lenient().when(orderRepository.findByIdForUpdate(o.getId())).thenReturn(Optional.of(o));
        return o;
    }

    private OrderItem line(Order o, Product p, ProductVariant v, long id, int qty) {
        OrderItem it = new OrderItem();
        OrderFixtures.set(it, "id", id);
        OrderFixtures.set(it, "order", o);
        OrderFixtures.set(it, "productId", p.getId());
        OrderFixtures.set(it, "variantId", v == null ? null : v.getId());
        OrderFixtures.set(it, "titleSnapshot", p.getTitle());
        OrderFixtures.set(it, "quantity", qty);
        OrderFixtures.set(it, "priceMinorSnapshot", 1_000);
        o.addLine(it);
        return it;
    }

    private CreateOrderCommand checkout(Product p, ProductVariant v, int qty, Long userId) {
        return new CreateOrderCommand(userId, 555L, "buyer",
                List.of(new CreateOrderCommand.Line(UuidUtil.toString(p.getId()),
                        v == null ? null : UuidUtil.toString(v.getId()), qty)),
                "Buyer", "+380000000000", null, null, "PICKUP", null, null, null, null,
                UuidUtil.toString(pay.getId()));
    }

    // ---------- checkout ----------

    @Test
    void checkout_takesUnitsThenLotsThenTellsTheQueue() {
        Product p = product(10);
        Order o = service.createOrder(checkout(p, null, 3, 7L));

        assertThat(p.getStock()).isEqualTo(7);
        OrderItem item = o.getItems().get(0);
        InOrder order = inOrder(holds, queue, lots);
        order.verify(holds).heldForOthers(p.getId(), null, 7L);
        order.verify(lots).take(p.getId(), null, 3, item);
        order.verify(holds).onStockTaken(p, null, 7);
        order.verify(queue).onOrderPlaced(eq(7L), eq(o.getId()), any());
    }

    @Test
    void checkout_variant_decrementsVariantAndRollup_andPassesTheVariantToLotsAndQueue() {
        Product p = product(0);
        ProductVariant m = variant(p, "M", 4);
        variant(p, "L", 2);

        Order o = service.createOrder(checkout(p, m, 3, 7L));

        assertThat(m.getStock()).isEqualTo(1);
        assertThat(p.getStock()).isEqualTo(3);
        verify(lots).take(p.getId(), m.getId(), 3, o.getItems().get(0));
        verify(holds).onStockTaken(p, m, 1);
    }

    @Test
    void checkout_guestWithoutUserId_doesNotCloseQueuePlaces() {
        Product p = product(10);
        service.createOrder(checkout(p, null, 1, null));
        verify(holds).heldForOthers(p.getId(), null, null);
        verify(queue, never()).onOrderPlaced(any(), any(), any());
    }

    @Test
    void checkout_unitsHeldForOthersAreNotForSale() {
        Product p = product(5);
        when(holds.heldForOthers(p.getId(), null, 7L)).thenReturn(3);

        assertThatThrownBy(() -> service.createOrder(checkout(p, null, 3, 7L)))
                .isInstanceOf(DomainException.BadRequest.class)
                .satisfies(e -> assertThat(((DomainException) e).args()).containsExactly("Мишка", 2));
        assertThat(p.getStock()).isEqualTo(5);
        verify(lots, never()).take(any(), any(), anyInt(), any());
    }

    @Test
    void checkout_heldForOthersLeavesEnough_goesThrough() {
        Product p = product(5);
        when(holds.heldForOthers(p.getId(), null, 7L)).thenReturn(3);
        service.createOrder(checkout(p, null, 2, 7L));
        assertThat(p.getStock()).isEqualTo(3);
    }

    @Test
    void checkout_variantHeldForOthers_namesTheVariantAndClampsAtZero() {
        Product p = product(0);
        ProductVariant m = variant(p, "M", 2);
        when(holds.heldForOthers(p.getId(), m.getId(), 7L)).thenReturn(5);

        assertThatThrownBy(() -> service.createOrder(checkout(p, m, 1, 7L))).isInstanceOf(DomainException.BadRequest.class)
                .satisfies(e -> assertThat(((DomainException) e).args()).containsExactly("Мишка (M)", 0));
    }

    @Test
    void checkout_oversell_refusedWithTheRealStock_nothingTouched() {
        Product p = product(2);
        assertThatThrownBy(() -> service.createOrder(checkout(p, null, 3, 7L))).isInstanceOf(DomainException.BadRequest.class)
                .satisfies(e -> assertThat(((DomainException) e).args()).containsExactly("Мишка", 2));
        assertThat(p.getStock()).isEqualTo(2);
        verify(lots, never()).take(any(), any(), anyInt(), any());
        verify(holds, never()).onStockTaken(any(), any(), anyInt());
    }

    @Test
    void checkout_variantOversell_refusedNamingTheVariant() {
        Product p = product(0);
        ProductVariant m = variant(p, "M", 1);
        assertThatThrownBy(() -> service.createOrder(checkout(p, m, 2, 7L))).isInstanceOf(DomainException.BadRequest.class)
                .satisfies(e -> assertThat(((DomainException) e).args()).containsExactly("Мишка (M)", 1));
        assertThat(m.getStock()).isEqualTo(1);
    }

    // ---------- giving back ----------

    @Test
    void reject_withRestock_givesEveryLineBackToItsLotsAndWakesTheQueue() {
        Product p = product(1);
        ProductVariant m = variant(p, "M", 1);
        Order o = order(OrderStatus.NEW);
        OrderItem it = line(o, p, m, 1, 3);

        app.lifecycle().reject(o.getId(), "нет", true);

        assertThat(m.getStock()).isEqualTo(4);
        assertThat(p.getStock()).isEqualTo(4);
        verify(lots).give(p.getId(), m.getId(), 3, it);
        verify(holds).onStockReturned(p, m);
        verify(productRepository).save(p);
        assertThat(it.getRestockedQty()).isEqualTo(3);
    }

    @Test
    void reject_withoutRestock_touchesNothing() {
        Product p = product(1);
        Order o = order(OrderStatus.NEW);
        line(o, p, null, 1, 3);

        app.lifecycle().reject(o.getId(), "нет", false);

        assertThat(p.getStock()).isEqualTo(1);
        verifyNoInteractions(lots);
        verify(holds, never()).onStockReturned(any(), any());
    }

    @Test
    void reject_variantDeletedFromCatalog_unitsGoBackOnTheProduct_noLotsNoQueue() {
        Product p = product(2);
        Order o = order(OrderStatus.NEW);
        OrderItem it = line(o, p, null, 1, 3);
        OrderFixtures.set(it, "variantId", UuidUtil.randomBytes()); // variant that no longer exists

        app.lifecycle().reject(o.getId(), "нет", true);

        assertThat(p.getStock()).isEqualTo(5);
        verifyNoInteractions(lots);
        verify(holds, never()).onStockReturned(any(), any());
        verify(productRepository).save(p);
    }

    @Test
    void reject_productDeletedFromCatalog_isSkipped() {
        Product p = product(2);
        Order o = order(OrderStatus.NEW);
        line(o, p, null, 1, 3);
        when(productRepository.findByIdForUpdate(p.getId())).thenReturn(Optional.empty());

        app.lifecycle().reject(o.getId(), "нет", true);

        verifyNoInteractions(lots);
    }

    @Test
    void reject_onlyUnitsNotAlreadyBackOrWrittenOffAreRestocked_andLineIsMarked() {
        Product p = product(0);
        Order o = order(OrderStatus.NEW);
        OrderItem it = line(o, p, null, 1, 5);
        OrderFixtures.set(it, "restockedQty", 2);
        OrderFixtures.set(it, "returnedQty", 2);

        app.lifecycle().reject(o.getId(), "нет", true);

        assertThat(p.getStock()).isEqualTo(3);
        verify(lots).give(p.getId(), null, 3, it);
        assertThat(it.getRestockedQty()).isEqualTo(5);
    }

    @Test
    void reject_fullyReturnedLine_givesNothing() {
        Product p = product(0);
        Order o = order(OrderStatus.NEW);
        OrderItem it = line(o, p, null, 1, 2);
        OrderFixtures.set(it, "returnedQty", 2);

        app.lifecycle().reject(o.getId(), "нет", true);

        assertThat(p.getStock()).isZero();
        verifyNoInteractions(lots);
        verify(productRepository, never()).findByIdForUpdate(any());
    }

    // ---------- admin edits ----------

    @Test
    void addItem_reservesUnitsLotsAndQueue() {
        Product p = product(5);
        Order o = order(OrderStatus.NEW);

        Order saved = app.editing().addItem(o.getId(), UuidUtil.toString(p.getId()), null, 2, true, false, "admin").order();

        assertThat(p.getStock()).isEqualTo(3);
        OrderItem it = saved.getItems().get(0);
        verify(lots).take(p.getId(), null, 2, it);
        verify(holds).onStockTaken(p, null, 3);
        // the admin path does not look at holds for others
        verify(holds, never()).heldForOthers(any(), any(), any());
    }

    @Test
    void addItem_sameGiftTwice_mergesIntoTheLine_reservesTheNewUnits() {
        Product p = product(5);
        Order o = order(OrderStatus.NEW);
        OrderItem it = line(o, p, null, 1, 1);
        OrderFixtures.set(it, "gift", true);

        app.editing().addItem(o.getId(), UuidUtil.toString(p.getId()), null, 2, true, false, "admin");

        assertThat(o.getItems()).hasSize(1);
        assertThat(it.getQuantity()).isEqualTo(3);
        assertThat(p.getStock()).isEqualTo(3);
        verify(lots).take(p.getId(), null, 2, it);
    }

    @Test
    void addItem_moreThanInStock_refused() {
        Product p = product(1);
        Order o = order(OrderStatus.NEW);
        assertThatThrownBy(() -> app.editing().addItem(o.getId(), UuidUtil.toString(p.getId()), null, 2, false, false, "admin"))
                .isInstanceOf(DomainException.BadRequest.class);
        assertThat(p.getStock()).isEqualTo(1);
        assertThat(o.getItems()).isEmpty();
    }

    @Test
    void removeItem_putsTheLineBackAndMarksIt() {
        Product p = product(1);
        Order o = order(OrderStatus.APPROVED);
        OrderItem it = line(o, p, null, 9, 2);

        app.swap().remove(o.getId(), 9, null, OrderItemSwap.Note.NONE, "admin");

        assertThat(p.getStock()).isEqualTo(3);
        assertThat(o.getItems()).isEmpty();
        verify(lots).give(p.getId(), null, 2, it);
        verify(holds).onStockReturned(p, null);
    }

    @Test
    void changeItemQuantity_up_reservesTheDelta() {
        Product p = product(5);
        ProductVariant m = variant(p, "M", 5);
        Order o = order(OrderStatus.NEW);
        OrderItem it = line(o, p, m, 9, 2);

        app.editing().changeItemQuantity(o.getId(), 9, 5, false, "admin");

        assertThat(m.getStock()).isEqualTo(2);
        assertThat(p.getStock()).isEqualTo(2);
        verify(lots).take(p.getId(), m.getId(), 3, it);
        verify(holds).onStockTaken(p, m, 2);
        assertThat(it.getQuantity()).isEqualTo(5);
    }

    @Test
    void changeItemQuantity_down_releasesTheDelta() {
        Product p = product(1);
        Order o = order(OrderStatus.NEW);
        OrderItem it = line(o, p, null, 9, 4);

        app.editing().changeItemQuantity(o.getId(), 9, 1, false, "admin");

        assertThat(p.getStock()).isEqualTo(4);
        verify(lots).give(p.getId(), null, 3, it);
        verify(holds).onStockReturned(p, null);
    }

    @Test
    void changeItemQuantity_same_touchesNoStock() {
        Product p = product(1);
        Order o = order(OrderStatus.NEW);
        line(o, p, null, 9, 4);

        app.editing().changeItemQuantity(o.getId(), 9, 4, false, "admin");

        verify(productRepository, never()).findByIdForUpdate(any());
        verifyNoInteractions(lots);
    }

    @Test
    void changeItemQuantity_moreThanInStock_refusedAndLineKept() {
        Product p = product(1);
        Order o = order(OrderStatus.NEW);
        OrderItem it = line(o, p, null, 9, 2);

        assertThatThrownBy(() -> app.editing().changeItemQuantity(o.getId(), 9, 9, false, "admin"))
                .isInstanceOf(DomainException.BadRequest.class);
        assertThat(p.getStock()).isEqualTo(1);
        assertThat(it.getQuantity()).isEqualTo(2);
    }

    @Test
    void changeItemQuantity_productGone_refused() {
        Product p = product(1);
        Order o = order(OrderStatus.NEW);
        line(o, p, null, 9, 2);
        when(productRepository.findByIdForUpdate(p.getId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> app.editing().changeItemQuantity(o.getId(), 9, 3, false, "admin"))
                .isInstanceOf(DomainException.BadRequest.class)
                .hasMessageContaining("product not found");
    }

    // ---------- case prize ----------

    @Test
    void removeCasePrizeForSwap_givesTheUnitBack() {
        Product p = product(0);
        ProductVariant m = variant(p, "M", 3);
        Order o = order(OrderStatus.NEW);
        OrderFixtures.set(o, "giftCaseStatus", GiftCaseRules.GIFT_CASE_OPENED);
        OrderItem it = line(o, p, m, 5, 1);
        OrderFixtures.set(it, "gift", true);
        OrderFixtures.set(it, "autoGift", true);
        OrderFixtures.set(it, "caseRarity", "RARE");

        app.giftCases().removeCasePrizeForSwap(o.getId());

        assertThat(m.getStock()).isEqualTo(4);
        assertThat(o.getItems()).isEmpty();
        verify(lots).give(p.getId(), m.getId(), 1, it);
    }

    @Test
    void chooseCasePrizeSize_movesTheHold_lotsGoBackThenTakeAgain() {
        Product p = product(0);
        ProductVariant m = variant(p, "M", 3);
        ProductVariant l = variant(p, "L", 1);
        Order o = order(OrderStatus.NEW);
        OrderFixtures.set(o, "giftCaseStatus", GiftCaseRules.GIFT_CASE_OPENED);
        OrderItem it = line(o, p, m, 5, 1);
        OrderFixtures.set(it, "gift", true);
        OrderFixtures.set(it, "autoGift", true);
        OrderFixtures.set(it, "caseRarity", "RARE");
        OrderFixtures.set(it, "variantPending", true);

        app.giftCases().chooseCasePrizeSize(o.getId(), UuidUtil.toString(l.getId()));

        assertThat(m.getStock()).isEqualTo(4);
        assertThat(l.getStock()).isZero();
        assertThat(p.getStock()).isEqualTo(4);
        InOrder io = inOrder(lots, productRepository);
        io.verify(lots).give(p.getId(), m.getId(), 1, it);
        io.verify(lots).take(p.getId(), l.getId(), 1, it);
        io.verify(productRepository).save(p);
        assertThat(it.getVariantId()).isEqualTo(l.getId());
    }
}
