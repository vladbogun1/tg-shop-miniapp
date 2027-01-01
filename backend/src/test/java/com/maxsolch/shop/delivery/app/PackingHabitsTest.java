package com.maxsolch.shop.delivery.app;

import com.maxsolch.shop.delivery.app.ParcelSizeService.CartLine;
import com.maxsolch.shop.delivery.app.ParcelSizeService.PackedGoods;
import com.maxsolch.shop.delivery.domain.NpBox;
import com.maxsolch.shop.delivery.domain.PackingMemoryEntry;
import com.maxsolch.shop.delivery.domain.Parcel;
import com.maxsolch.shop.delivery.domain.ParcelPacking.Unit;
import com.maxsolch.shop.delivery.infra.PackingMemoryStore;
import com.maxsolch.shop.order.app.ShippingOrder;
import com.maxsolch.shop.order.domain.DeliveryMethod;
import com.maxsolch.shop.order.domain.NpServiceType;
import com.maxsolch.shop.order.domain.OrderStatus;
import com.maxsolch.shop.platform.util.UuidUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The checkout's parcel: the packers' usual box for these goods, then for this set of categories, then the sizes. */
class PackingHabitsTest {

    private static final Instant AT = Instant.parse("2027-01-01T10:00:00Z");
    private static final String KEYBOARD = "11111111-1111-1111-1111-111111111111";
    private static final String MOUSE = "22222222-2222-2222-2222-222222222222";

    private final ParcelSizeService parcels = mock(ParcelSizeService.class);
    private final NpBoxCatalog catalog = mock(NpBoxCatalog.class);
    private final PackingMemoryStore memory = mock(PackingMemoryStore.class);
    private final PackingHabits habits = new PackingHabits(parcels, catalog, memory, null);

    private final NpBox box2 = box("Коробка 2 кг", NpBox.KIND_BOX, "100", 5000);
    private final NpBox bag = box("Пакет 1 кг", NpBox.KIND_BAG, null, 0);
    private final Parcel bySize = new Parcel(1000, 380, 150, 50, "по размерам");
    private final List<CartLine> cart = List.of(new CartLine(KEYBOARD, null, 1));
    private final Map<String, Integer> oneKeyboard = Map.of("klaviatury", 1);
    private final String exact = PackingHabits.exactKey(cart);
    private final String kind = PackingHabits.kindKey(oneKeyboard);

    private static NpBox box(String name, String type, String heights, long pack) {
        NpBox b = new NpBox();
        b.setId(UuidUtil.randomBytes());
        b.setName(name);
        b.setKind(type);
        b.setLengthMm(340);
        b.setWidthMm(240);
        b.setHeightsMm(heights);
        b.setTareG(200);
        b.setPackMinor(pack);
        return b;
    }

    private static PackingMemoryEntry used(String key, NpBox b, Integer height, int uses) {
        return new PackingMemoryEntry(key, "k", b.getId(), b.getLengthMm(), b.getWidthMm(), height, uses, AT);
    }

    @BeforeEach
    void setUp() {
        when(parcels.forCart(any())).thenReturn(bySize);
        when(parcels.packedGoods(any()))
                .thenReturn(new PackedGoods(List.of(new Unit(900, 380, 150, 50, true)), oneKeyboard));
        for (NpBox b : List.of(box2, bag)) {
            when(catalog.findUsable(argThat(id -> Arrays.equals(id, b.getId())))).thenReturn(Optional.of(b));
            when(catalog.find(argThat(id -> Arrays.equals(id, b.getId())))).thenReturn(Optional.of(b));
        }
    }

    @Test
    void aKeyboardTheSizesPutInABagIsPricedInTheBoxItUsuallyLeavesIn() {
        when(memory.boxesFor(List.of(exact, kind))).thenReturn(List.of(used(kind, box2, 100, 2)));

        Parcel p = habits.forCart(cart, NpServiceType.WAREHOUSE);

        assertThat(p.packMinor()).isEqualTo(5000);
        assertThat(p.heightMm()).isEqualTo(100);
        assertThat(p.weightG()).isEqualTo(900 + 200);
    }

    @Test
    void theSameGoodsBeatTheSameKindWhateverTheUses() {
        when(memory.boxesFor(anyList())).thenReturn(List.of(used(kind, box2, 100, 40), used(exact, bag, null, 1)));
        assertThat(habits.forCart(cart, NpServiceType.WAREHOUSE).packMinor()).isZero();
    }

    @Test
    void aLockerGetsTheNextUsualBoxItsCellTakesElseTheSizes() {
        NpBox mat = box("КОВРИК СТРЕЧ", NpBox.KIND_BOX, "10", 0);
        mat.setLengthMm(550);
        mat.setWidthMm(480);
        when(catalog.findUsable(argThat(id -> Arrays.equals(id, mat.getId())))).thenReturn(Optional.of(mat));

        when(memory.boxesFor(anyList())).thenReturn(List.of(used(exact, mat, 10, 9), used(exact, box2, 100, 1)));
        assertThat(habits.forCart(cart, NpServiceType.POSTOMAT).heightMm()).isEqualTo(100);
        assertThat(habits.forCart(cart, NpServiceType.WAREHOUSE).lengthMm()).isEqualTo(550);

        when(memory.boxesFor(anyList())).thenReturn(List.of(used(exact, mat, 10, 9)));
        assertThat(habits.forCart(cart, NpServiceType.POSTOMAT)).isSameAs(bySize);
    }

    @Test
    void oneUseOfAKindIsNotAHabit() {
        when(memory.boxesFor(anyList())).thenReturn(List.of(used(kind, box2, 100, 1)));
        assertThat(habits.forCart(cart, NpServiceType.WAREHOUSE)).isSameAs(bySize);
    }

    @Test
    void aBoxThePackersNoLongerHaveOrFoldSoIsSkipped() {
        NpBox gone = box("Удалённая", NpBox.KIND_BOX, "100", 5000);
        when(catalog.findUsable(argThat(id -> Arrays.equals(id, gone.getId())))).thenReturn(Optional.empty());
        when(memory.boxesFor(anyList())).thenReturn(List.of(used(exact, gone, 100, 9), used(exact, box2, 77, 8)));
        assertThat(habits.forCart(cart, NpServiceType.WAREHOUSE)).isSameAs(bySize);
    }

    @Test
    void documentsAndAnEmptyCartStayAsTheSizesSay() {
        Parcel documents = bySize.withDocuments(true);
        when(parcels.forCart(any())).thenReturn(documents);
        assertThat(habits.forCart(cart, NpServiceType.WAREHOUSE)).isSameAs(documents);

        when(parcels.forCart(any())).thenReturn(bySize);
        when(parcels.packedGoods(any())).thenReturn(new PackedGoods(List.of(), Map.of()));
        assertThat(habits.forCart(null, NpServiceType.WAREHOUSE)).isSameAs(bySize);
        verify(memory, never()).boxesFor(any());
    }

    @Test
    void packingTeachesTheOrderAndBothCartKeysWithoutTheGift() {
        PackingMemoryEntry packed = new PackingMemoryEntry("order-sig", "id@100", box2.getId(), 340, 240, 100, 1, AT);

        habits.learn(order(new ShippingOrder.Line(KEYBOARD, null, "K", null, 1, 0, 100, false),
                new ShippingOrder.Line(MOUSE, null, "gift", null, 1, 0, 0, true)), packed, AT);

        ArgumentCaptor<PackingMemoryEntry> e = ArgumentCaptor.forClass(PackingMemoryEntry.class);
        verify(memory, times(3)).remember(e.capture(), any());
        assertThat(e.getAllValues()).extracting(PackingMemoryEntry::goodsSig).containsExactly("order-sig", exact, kind);
        assertThat(e.getAllValues()).extracting(PackingMemoryEntry::boxKey).containsOnly("id@100");
        verify(parcels).packedGoods(cart);
    }

    @Test
    void aBagIsOneHabitWhateverItsThickness() {
        habits.learn(order(new ShippingOrder.Line(KEYBOARD, null, "K", null, 1, 0, 100, false)),
                new PackingMemoryEntry("order-sig", "id@57", bag.getId(), 340, 240, 57, 1, AT), AT);

        ArgumentCaptor<PackingMemoryEntry> e = ArgumentCaptor.forClass(PackingMemoryEntry.class);
        verify(memory, times(3)).remember(e.capture(), any());
        assertThat(e.getAllValues().get(0).boxKey()).isEqualTo("id@57");
        assertThat(e.getAllValues().get(1).boxKey()).isEqualTo(UuidUtil.toString(bag.getId()) + "@bag");
        assertThat(e.getAllValues().get(1).heightMm()).isNull();
    }

    @Test
    void typedInSidesTeachOnlyTheOrder() {
        habits.learn(order(new ShippingOrder.Line(KEYBOARD, null, "K", null, 1, 0, 100, false)),
                new PackingMemoryEntry("order-sig", "custom:1x1x1", null, 1, 1, 1, 1, AT), AT);
        verify(memory, times(1)).remember(any(), any());
    }

    @Test
    void aFailedHintDoesNotFailThePacking() {
        doThrow(new IllegalStateException("db")).when(memory)
                .remember(argThat(x -> x != null && x.goodsSig().startsWith("cart:")), any());
        assertThatCode(() -> habits.learn(order(new ShippingOrder.Line(KEYBOARD, null, "K", null, 1, 0, 100, false)),
                new PackingMemoryEntry("order-sig", "id@100", box2.getId(), 340, 240, 100, 1, AT), AT))
                .doesNotThrowAnyException();
    }

    @Test
    void theKeyIgnoresLineOrderAndSplitLinesAndEmptyVariants() {
        List<CartLine> a = List.of(new CartLine(KEYBOARD, "", 1), new CartLine(MOUSE, "v", 1),
                new CartLine(KEYBOARD, null, 1));
        List<CartLine> b = List.of(new CartLine(MOUSE, "v", 1), new CartLine(KEYBOARD, null, 2));
        assertThat(PackingHabits.exactKey(a)).isEqualTo(PackingHabits.exactKey(b)).startsWith("cart:").hasSize(37);
        assertThat(PackingHabits.exactKey(b)).isNotEqualTo(exact);
        List<CartLine> dirty = new ArrayList<>(b);
        dirty.add(null);
        assertThat(PackingHabits.exactKey(dirty)).isEqualTo(PackingHabits.exactKey(b));
    }

    private static ShippingOrder order(ShippingOrder.Line... lines) {
        return new ShippingOrder(NpFixtures.ORDER, "01020304", OrderStatus.APPROVED, DeliveryMethod.NOVA_POSHTA,
                NpServiceType.WAREHOUSE, "city", "Харків", "wh-1", "Відділення №1", null, null, null, null,
                "Петренко Іван", null, null, null, "+380991090362", false, 1000_00, 0, true, 0, false, false, false,
                null, null, null, List.of(lines), "", null, null, false);
    }
}
